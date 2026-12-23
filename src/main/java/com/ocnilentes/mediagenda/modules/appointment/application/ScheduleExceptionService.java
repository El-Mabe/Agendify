package com.ocnilentes.mediagenda.modules.appointment.application;

import com.ocnilentes.mediagenda.modules.appointment.domain.exception.ScheduleExceptionConflictException;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ClinicSchedule;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleException;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.AppointmentRepository;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.ScheduleExceptionRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Horarios especiales por fecha (la doctora entra o sale a otra hora, o mueve el almuerzo). Hay uno por
 * consultorio y fecha: guardar de nuevo reemplaza el anterior. Nunca deja citas fuera del horario.
 */
@Service
public class ScheduleExceptionService {

    static final int MAX_DAYS_PER_REQUEST = 92;
    static final int MAX_LIST_DAYS = 366;
    static final int MAX_REASON_LENGTH = 200;
    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/Bogota");

    private final ScheduleExceptionRepository exceptionRepository;
    private final AppointmentRepository appointmentRepository;
    private final Clock clock;

    @Autowired
    public ScheduleExceptionService(
            ScheduleExceptionRepository exceptionRepository,
            AppointmentRepository appointmentRepository
    ) {
        this(exceptionRepository, appointmentRepository, Clock.system(CLINIC_ZONE));
    }

    ScheduleExceptionService(
            ScheduleExceptionRepository exceptionRepository,
            AppointmentRepository appointmentRepository,
            Clock clock
    ) {
        this.exceptionRepository = exceptionRepository;
        this.appointmentRepository = appointmentRepository;
        this.clock = clock;
    }

    /**
     * @param endDate opcional; con él se guarda el mismo horario cada día del rango (sin domingos ni festivos).
     * @param consultorio opcional; null = ambos, con las mismas horas. Se guardan los dos o ninguno.
     * @param lunchStart y lunchEnd opcionales; sin ellos no hay almuerzo.
     * @param userId id del usuario del panel que guarda.
     */
    public record SaveCommand(
            LocalDate date,
            LocalDate endDate,
            Consultorio consultorio,
            LocalTime startTime,
            LocalTime endTime,
            LocalTime lunchStart,
            LocalTime lunchEnd,
            String reason,
            String userId
    ) {
    }

    @Transactional
    public List<ScheduleException> save(SaveCommand command) {
        if (command == null || command.date() == null) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "date is required.");
        }
        LocalDate from = command.date();
        LocalDate to = command.endDate() == null ? from : command.endDate();
        if (from.isBefore(LocalDate.now(clock))) {
            throw ApiException.unprocessable("PAST_DATE", "Past dates cannot be changed.");
        }
        if (to.isBefore(from)) {
            throw ApiException.unprocessable("INVALID_RANGE", "endDate cannot be before date.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS_PER_REQUEST) {
            throw ApiException.unprocessable(
                    "EXCEPTION_RANGE_TOO_LARGE",
                    "At most " + MAX_DAYS_PER_REQUEST + " days can be changed at once."
            ).withDetails(Map.of("maxDays", MAX_DAYS_PER_REQUEST));
        }
        validateTimes(command);
        String reason = normalizeReason(command.reason());

        Set<LocalDate> holidays = appointmentRepository.findHolidays();
        List<LocalDate> days = from.datesUntil(to.plusDays(1))
                .filter(day -> day.getDayOfWeek() != DayOfWeek.SUNDAY && !holidays.contains(day))
                .toList();
        if (days.isEmpty()) {
            throw ApiException.unprocessable("CLINIC_CLOSED", "The clinic is closed on those dates (Sunday or holiday).");
        }

        List<Consultorio> offices = command.consultorio() == null
                ? List.of(Consultorio.values())
                : List.of(command.consultorio());
        List<ScheduleException> current = exceptionRepository.findBetween(from, to);
        Instant now = Instant.now(clock);
        List<ScheduleException> exceptions = days.stream()
                .flatMap(day -> offices.stream().map(office -> new ScheduleException(
                        currentId(current, office, day),
                        day,
                        office,
                        command.startTime(),
                        command.endTime(),
                        command.lunchStart(),
                        command.lunchEnd(),
                        reason,
                        now,
                        command.userId()
                )))
                .toList();

        List<Appointment> conflicts = new ArrayList<>();
        for (ScheduleException exception : exceptions) {
            conflicts.addAll(outside(exception.consultorio(), exception.date(), exception.slots()));
        }
        failOnConflicts(conflicts);
        return exceptionRepository.saveAll(exceptions);
    }

    public List<ScheduleException> list(LocalDate from, LocalDate to) {
        LocalDate start = from == null ? LocalDate.now(clock) : from;
        LocalDate end = to == null ? start.plusDays(60) : to;
        if (end.isBefore(start)) {
            throw ApiException.unprocessable("INVALID_RANGE", "to cannot be before from.");
        }
        if (ChronoUnit.DAYS.between(start, end) + 1 > MAX_LIST_DAYS) {
            throw ApiException.unprocessable(
                    "EXCEPTION_RANGE_TOO_LARGE",
                    "At most " + MAX_LIST_DAYS + " days can be listed at once."
            ).withDetails(Map.of("maxDays", MAX_LIST_DAYS));
        }
        return exceptionRepository.findBetween(start, end);
    }

    /**
     * El día vuelve al horario normal; falla si alguna cita quedaría por fuera.
     *
     * @return false si no existe.
     */
    @Transactional
    public boolean delete(String id) {
        ScheduleException exception = StringUtils.hasText(id)
                ? exceptionRepository.findById(id.trim()).orElse(null)
                : null;
        if (exception == null) {
            return false;
        }
        failOnConflicts(outside(
                exception.consultorio(),
                exception.date(),
                ClinicSchedule.slotsFor(exception.consultorio(), exception.date())
        ));
        exceptionRepository.deleteById(exception.id());
        return true;
    }

    /** Id del horario que se reemplaza, o uno nuevo si ese día no tenía. */
    private static String currentId(List<ScheduleException> current, Consultorio office, LocalDate day) {
        return current.stream()
                .filter(exception -> exception.consultorio() == office && exception.date().equals(day))
                .map(ScheduleException::id)
                .findFirst()
                .orElseGet(() -> UUID.randomUUID().toString());
    }

    /** Citas que quedarían por fuera. Los adicionales no cuentan: ya están por fuera a propósito. */
    private List<Appointment> outside(Consultorio consultorio, LocalDate day, List<LocalTime> slots) {
        return appointmentRepository.findByDate(day).stream()
                .filter(appointment -> appointment.consultorio() == consultorio)
                .filter(appointment -> !appointment.additional())
                .filter(appointment -> !slots.contains(appointment.time()))
                .toList();
    }

    private static void failOnConflicts(List<Appointment> conflicts) {
        if (!conflicts.isEmpty()) {
            throw new ScheduleExceptionConflictException(conflicts.stream()
                    .sorted(Comparator.comparing(Appointment::date).thenComparing(Appointment::time)
                            .thenComparing(Appointment::consultorio))
                    .toList());
        }
    }

    private static void validateTimes(SaveCommand command) {
        LocalTime start = command.startTime();
        LocalTime end = command.endTime();
        if (start == null || end == null || !start.isBefore(end)) {
            throw ApiException.unprocessable(
                    "INVALID_SCHEDULE_TIME", "startTime and endTime are required and startTime must be first.");
        }
        LocalTime lunchStart = command.lunchStart();
        LocalTime lunchEnd = command.lunchEnd();
        if ((lunchStart == null) != (lunchEnd == null)) {
            throw ApiException.unprocessable(
                    "INVALID_LUNCH_TIME", "Send lunchStart and lunchEnd together, or neither for no lunch.");
        }
        if (lunchStart != null
                && !(start.isBefore(lunchStart) && lunchStart.isBefore(lunchEnd) && lunchEnd.isBefore(end))) {
            throw ApiException.unprocessable("INVALID_LUNCH_TIME", "Lunch must be inside the working hours.");
        }
        if (!ClinicSchedule.isSlotAligned(start) || !ClinicSchedule.isSlotAligned(end)) {
            throw ApiException.unprocessable(
                    "INVALID_SCHEDULE_TIME", "Times must be on the hour, :20 or :40 (e.g. 07:00, 10:20).");
        }
        if (lunchStart != null
                && (!ClinicSchedule.isSlotAligned(lunchStart) || !ClinicSchedule.isSlotAligned(lunchEnd))) {
            throw ApiException.unprocessable(
                    "INVALID_LUNCH_TIME", "Times must be on the hour, :20 or :40 (e.g. 12:00, 12:40).");
        }
    }

    private static String normalizeReason(String reason) {
        if (!StringUtils.hasText(reason)) {
            return null;
        }
        String trimmed = reason.trim();
        if (trimmed.length() > MAX_REASON_LENGTH) {
            throw ApiException.unprocessable(
                    "REASON_TOO_LONG", "reason allows at most " + MAX_REASON_LENGTH + " characters.");
        }
        return trimmed;
    }
}
