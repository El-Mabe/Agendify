package com.ocnilentes.mediagenda.modules.appointment.application;

import com.ocnilentes.mediagenda.modules.appointment.domain.exception.ScheduleBlockConflictException;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ClinicSchedule;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleBlock;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleException;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.AppointmentRepository;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.ScheduleBlockRepository;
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
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Crea, lista y elimina bloqueos de agenda (desde el panel). El bot no ofrece lo bloqueado y el
 * panel no deja agendar ahí; no escriben en Google Sheets. Los errores llevan un código estable
 * que el front traduce (docs/PANEL-API-CONTRACT.md).
 */
@Service
public class ScheduleBlockService {

    static final int MAX_DAYS_PER_REQUEST = 92;
    static final int MAX_LIST_DAYS = 366;
    static final int MAX_REASON_LENGTH = 200;
    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/Bogota");

    private final ScheduleBlockRepository scheduleBlockRepository;
    private final AppointmentRepository appointmentRepository;
    private final ScheduleExceptionRepository scheduleExceptionRepository;
    private final Clock clock;

    @Autowired
    public ScheduleBlockService(
            ScheduleBlockRepository scheduleBlockRepository,
            AppointmentRepository appointmentRepository,
            ScheduleExceptionRepository scheduleExceptionRepository
    ) {
        this(scheduleBlockRepository, appointmentRepository, scheduleExceptionRepository, Clock.system(CLINIC_ZONE));
    }

    ScheduleBlockService(
            ScheduleBlockRepository scheduleBlockRepository,
            AppointmentRepository appointmentRepository,
            ScheduleExceptionRepository scheduleExceptionRepository,
            Clock clock
    ) {
        this.scheduleBlockRepository = scheduleBlockRepository;
        this.appointmentRepository = appointmentRepository;
        this.scheduleExceptionRepository = scheduleExceptionRepository;
        this.clock = clock;
    }

    /**
     * @param endDate opcional; con él se bloquea cada día del rango (sin domingos).
     * @param startTime y endTime opcionales; sin ellos se bloquea el día completo. endTime es exclusivo.
     * @param consultorio opcional; null = ambos.
     * @param createdBy id del usuario del panel que crea el bloqueo.
     */
    public record CreateCommand(
            LocalDate date,
            LocalDate endDate,
            LocalTime startTime,
            LocalTime endTime,
            Consultorio consultorio,
            String reason,
            String createdBy
    ) {
    }

    @Transactional
    public List<ScheduleBlock> create(CreateCommand command) {
        if (command == null || command.date() == null) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "date is required.");
        }
        LocalDate from = command.date();
        LocalDate to = command.endDate() == null ? from : command.endDate();
        LocalDate today = LocalDate.now(clock);
        if (from.isBefore(today)) {
            throw ApiException.unprocessable("PAST_DATE", "Past dates cannot be blocked.");
        }
        if (to.isBefore(from)) {
            throw ApiException.unprocessable("INVALID_RANGE", "endDate cannot be before date.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS_PER_REQUEST) {
            throw ApiException.unprocessable(
                    "BLOCK_RANGE_TOO_LARGE",
                    "At most " + MAX_DAYS_PER_REQUEST + " days can be blocked at once."
            ).withDetails(Map.of("maxDays", MAX_DAYS_PER_REQUEST));
        }
        validateTimes(command.startTime(), command.endTime());
        String reason = normalizeReason(command.reason());

        List<Consultorio> targets = command.consultorio() == null
                ? List.of(Consultorio.values())
                : List.of(command.consultorio());

        List<ScheduleException> exceptions = scheduleExceptionRepository.findBetween(from, to);
        List<LocalDate> days = new ArrayList<>();
        List<Appointment> conflicts = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            if (day.getDayOfWeek() == DayOfWeek.SUNDAY) {
                continue;
            }
            if (command.startTime() != null
                    && !rangeHasSlots(targets, day, command.startTime(), command.endTime(), exceptions)) {
                continue;
            }
            days.add(day);
            for (Appointment appointment : appointmentRepository.findByDate(day)) {
                if (targets.contains(appointment.consultorio())
                        && inRange(appointment.time(), command.startTime(), command.endTime())) {
                    conflicts.add(appointment);
                }
            }
        }

        if (days.isEmpty()) {
            throw ApiException.unprocessable("NOTHING_TO_BLOCK", command.startTime() == null
                    ? "The range only has Sundays; there is nothing to block."
                    : "That time range does not match the office hours.");
        }
        if (!conflicts.isEmpty()) {
            conflicts.sort(Comparator.comparing(Appointment::date)
                    .thenComparing(Appointment::time)
                    .thenComparing(Appointment::consultorio));
            throw new ScheduleBlockConflictException(conflicts);
        }

        Instant now = Instant.now(clock);
        List<ScheduleBlock> blocks = days.stream()
                .map(day -> new ScheduleBlock(
                        UUID.randomUUID().toString(),
                        day,
                        command.startTime(),
                        command.endTime(),
                        command.consultorio(),
                        reason,
                        now,
                        command.createdBy()
                ))
                .toList();
        return scheduleBlockRepository.saveAll(blocks);
    }

    public List<ScheduleBlock> list(LocalDate from, LocalDate to) {
        LocalDate start = from == null ? LocalDate.now(clock) : from;
        LocalDate end = to == null ? start.plusDays(60) : to;
        if (end.isBefore(start)) {
            throw ApiException.unprocessable("INVALID_RANGE", "to cannot be before from.");
        }
        if (ChronoUnit.DAYS.between(start, end) + 1 > MAX_LIST_DAYS) {
            throw ApiException.unprocessable(
                    "BLOCK_RANGE_TOO_LARGE",
                    "At most " + MAX_LIST_DAYS + " days can be listed at once."
            ).withDetails(Map.of("maxDays", MAX_LIST_DAYS));
        }
        return scheduleBlockRepository.findBetween(start, end);
    }

    /** @return false si el bloqueo no existe. */
    @Transactional
    public boolean delete(String id) {
        if (!StringUtils.hasText(id) || scheduleBlockRepository.findById(id.trim()).isEmpty()) {
            return false;
        }
        scheduleBlockRepository.deleteById(id.trim());
        return true;
    }

    private static void validateTimes(LocalTime start, LocalTime end) {
        if (start == null && end == null) {
            return;
        }
        if (start == null || end == null) {
            throw ApiException.unprocessable(
                    "INVALID_BLOCK_TIME", "Send startTime and endTime together, or neither for a full day.");
        }
        if (!start.isBefore(end)) {
            throw ApiException.unprocessable("INVALID_BLOCK_TIME", "startTime must be before endTime.");
        }
        if (!ClinicSchedule.isSlotAligned(start) || !ClinicSchedule.isSlotAligned(end)) {
            throw ApiException.unprocessable(
                    "INVALID_BLOCK_TIME", "Times must be on the hour, :20 or :40 (e.g. 08:00, 10:20).");
        }
    }

    private static boolean rangeHasSlots(
            List<Consultorio> targets,
            LocalDate day,
            LocalTime start,
            LocalTime end,
            List<ScheduleException> exceptions
    ) {
        for (Consultorio consultorio : targets) {
            for (LocalTime slot : ClinicSchedule.slotsFor(consultorio, day, exceptions)) {
                if (inRange(slot, start, end)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean inRange(LocalTime time, LocalTime start, LocalTime end) {
        return start == null || (!time.isBefore(start) && time.isBefore(end));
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
