package com.ocnilentes.mediagenda.modules.appointment.application;

import com.ocnilentes.mediagenda.modules.appointment.domain.exception.ScheduleBlockConflictException;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ClinicSchedule;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleBlock;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.AppointmentRepository;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.ScheduleBlockRepository;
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
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Crea, lista y elimina bloqueos de agenda. Los bloqueos solo afectan lo que el bot
 * ofrece; no escriben en Google Sheets.
 */
@Service
public class ScheduleBlockService {

    static final int MAX_DAYS_PER_REQUEST = 92;
    static final int MAX_LIST_DAYS = 366;
    static final int MAX_REASON_LENGTH = 200;
    private static final int SLOT_MINUTES = 20;
    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/Bogota");

    private final ScheduleBlockRepository scheduleBlockRepository;
    private final AppointmentRepository appointmentRepository;
    private final Clock clock;

    @Autowired
    public ScheduleBlockService(
            ScheduleBlockRepository scheduleBlockRepository,
            AppointmentRepository appointmentRepository
    ) {
        this(scheduleBlockRepository, appointmentRepository, Clock.system(CLINIC_ZONE));
    }

    ScheduleBlockService(
            ScheduleBlockRepository scheduleBlockRepository,
            AppointmentRepository appointmentRepository,
            Clock clock
    ) {
        this.scheduleBlockRepository = scheduleBlockRepository;
        this.appointmentRepository = appointmentRepository;
        this.clock = clock;
    }

    /**
     * @param endDate opcional; con él se bloquea cada día del rango (sin domingos).
     * @param startTime y endTime opcionales; sin ellos se bloquea el día completo. endTime es exclusivo.
     * @param consultorio opcional; null = ambos.
     */
    public record CreateCommand(
            LocalDate date,
            LocalDate endDate,
            LocalTime startTime,
            LocalTime endTime,
            Consultorio consultorio,
            String reason
    ) {
    }

    @Transactional
    public List<ScheduleBlock> create(CreateCommand command) {
        if (command == null || command.date() == null) {
            throw new IllegalArgumentException("La fecha (date) es obligatoria");
        }
        LocalDate from = command.date();
        LocalDate to = command.endDate() == null ? from : command.endDate();
        LocalDate today = LocalDate.now(clock);
        if (from.isBefore(today)) {
            throw new IllegalArgumentException("No se pueden bloquear fechas pasadas");
        }
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("endDate no puede ser anterior a date");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS_PER_REQUEST) {
            throw new IllegalArgumentException(
                    "Se pueden bloquear máximo " + MAX_DAYS_PER_REQUEST + " días por solicitud");
        }
        validateTimes(command.startTime(), command.endTime());
        String reason = normalizeReason(command.reason());

        List<Consultorio> targets = command.consultorio() == null
                ? List.of(Consultorio.values())
                : List.of(command.consultorio());

        List<LocalDate> days = new ArrayList<>();
        List<Appointment> conflicts = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            if (day.getDayOfWeek() == DayOfWeek.SUNDAY) {
                continue;
            }
            if (command.startTime() != null
                    && !rangeHasSlots(targets, day, command.startTime(), command.endTime())) {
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
            throw new IllegalArgumentException(command.startTime() == null
                    ? "El rango solo contiene domingos; no hay nada que bloquear"
                    : "Ese rango de horas no coincide con horarios de atención del consultorio");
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
                        now
                ))
                .toList();
        return scheduleBlockRepository.saveAll(blocks);
    }

    public List<ScheduleBlock> list(LocalDate from, LocalDate to) {
        LocalDate start = from == null ? LocalDate.now(clock) : from;
        LocalDate end = to == null ? start.plusDays(60) : to;
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("to no puede ser anterior a from");
        }
        if (ChronoUnit.DAYS.between(start, end) + 1 > MAX_LIST_DAYS) {
            throw new IllegalArgumentException("El rango máximo de consulta es " + MAX_LIST_DAYS + " días");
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
            throw new IllegalArgumentException("startTime y endTime se envían juntos (o ninguno para el día completo)");
        }
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("startTime debe ser anterior a endTime");
        }
        if (!isSlotAligned(start) || !isSlotAligned(end)) {
            throw new IllegalArgumentException("Las horas deben ser en punto, :20 o :40 (ej. 08:00, 10:20)");
        }
    }

    private static boolean isSlotAligned(LocalTime time) {
        return time.getSecond() == 0 && time.getNano() == 0 && time.getMinute() % SLOT_MINUTES == 0;
    }

    private static boolean rangeHasSlots(List<Consultorio> targets, LocalDate day, LocalTime start, LocalTime end) {
        for (Consultorio consultorio : targets) {
            for (LocalTime slot : ClinicSchedule.slotsFor(consultorio, day)) {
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
            throw new IllegalArgumentException("reason admite máximo " + MAX_REASON_LENGTH + " caracteres");
        }
        return trimmed;
    }
}
