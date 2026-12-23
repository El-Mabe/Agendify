package com.ocnilentes.mediagenda.modules.report.application;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.AttendanceStatus;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.PanelAppointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.PanelAppointmentRepository;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Patients who attended in a day, week (Monday to Saturday), month or year. Computed on every request,
 * so a later correction of the attendance shows up by itself.
 */
@Service
public class AttendanceReportService {

    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/Bogota");

    private final PanelAppointmentRepository appointmentRepository;
    private final Clock clock;

    @Autowired
    public AttendanceReportService(PanelAppointmentRepository appointmentRepository) {
        this(appointmentRepository, Clock.system(CLINIC_ZONE));
    }

    AttendanceReportService(PanelAppointmentRepository appointmentRepository, Clock clock) {
        this.appointmentRepository = appointmentRepository;
        this.clock = clock;
    }

    public enum Period {
        DAY, WEEK, MONTH, YEAR
    }

    /**
     * @param period null means DAY
     * @param date   any day inside the period; null means today
     */
    public AttendanceReport report(Period period, LocalDate date) {
        LocalDateTime now = LocalDateTime.now(clock.withZone(CLINIC_ZONE));
        Period effective = period == null ? Period.DAY : period;
        LocalDate day = date == null ? now.toLocalDate() : date;
        LocalDate from = switch (effective) {
            case DAY -> day;
            case WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTH -> day.withDayOfMonth(1);
            case YEAR -> day.withDayOfYear(1);
        };
        LocalDate to = switch (effective) {
            case DAY -> day;
            case WEEK -> from.plusDays(5);
            case MONTH -> day.with(TemporalAdjusters.lastDayOfMonth());
            case YEAR -> day.with(TemporalAdjusters.lastDayOfYear());
        };

        List<Appointment> appointments = appointmentRepository.findActiveBetween(from, to, null).stream()
                .map(PanelAppointment::appointment)
                .toList();
        List<Appointment> attended = appointments.stream().filter(AttendanceReportService::attended).toList();
        List<Appointment> unresolved = appointments.stream()
                .filter(appointment -> unresolved(appointment, now))
                .toList();
        boolean daily = effective == Period.DAY;
        return new AttendanceReport(
                effective,
                from,
                to,
                Totals.of(attended, unresolved),
                daily ? List.of() : buckets(effective, from, to, attended, unresolved),
                daily ? attended.stream().map(Visit::of).toList() : List.of(),
                daily ? unresolved.stream().map(Visit::of).toList() : List.of()
        );
    }

    /** One row per day, or per month in the yearly report. */
    private static List<Bucket> buckets(
            Period period,
            LocalDate from,
            LocalDate to,
            List<Appointment> attended,
            List<Appointment> unresolved
    ) {
        List<Bucket> buckets = new ArrayList<>();
        LocalDate start = from;
        while (!start.isAfter(to)) {
            LocalDate first = start;
            LocalDate next = period == Period.YEAR ? start.plusMonths(1) : start.plusDays(1);
            buckets.add(new Bucket(first, Totals.of(within(attended, first, next), within(unresolved, first, next))));
            start = next;
        }
        return buckets;
    }

    private static List<Appointment> within(List<Appointment> appointments, LocalDate from, LocalDate toExclusive) {
        return appointments.stream()
                .filter(appointment -> !appointment.date().isBefore(from) && appointment.date().isBefore(toExclusive))
                .toList();
    }

    private static boolean attended(Appointment appointment) {
        return AttendanceStatus.parse(appointment.asistencia()).orElse(null) == AttendanceStatus.ASISTIO;
    }

    /** Its time already passed and nobody recorded whether the patient attended. */
    private static boolean unresolved(Appointment appointment, LocalDateTime now) {
        if (LocalDateTime.of(appointment.date(), appointment.time()).isAfter(now)) {
            return false;
        }
        AttendanceStatus status = AttendanceStatus.parse(appointment.asistencia()).orElse(null);
        return status == null || status == AttendanceStatus.CONFIRMO || status == AttendanceStatus.LLEGO;
    }

    /**
     * @param buckets    one per day (WEEK, MONTH) or month (YEAR); empty for DAY
     * @param patients   who attended; only for DAY
     * @param unresolved appointments still without a final attendance; only for DAY
     */
    public record AttendanceReport(
            Period period,
            LocalDate from,
            LocalDate to,
            Totals totals,
            List<Bucket> buckets,
            List<Visit> patients,
            List<Visit> unresolved
    ) {
    }

    /** `officeA`, `officeB` and `additional` are parts of `attended`; `unresolved` is not. */
    public record Totals(int attended, int officeA, int officeB, int additional, int unresolved) {

        static Totals of(List<Appointment> attended, List<Appointment> unresolved) {
            int officeA = (int) attended.stream().filter(item -> item.consultorio() == Consultorio.A).count();
            int additional = (int) attended.stream().filter(Appointment::additional).count();
            return new Totals(attended.size(), officeA, attended.size() - officeA, additional, unresolved.size());
        }
    }

    public record Bucket(LocalDate from, Totals totals) {
    }

    public record Visit(
            String id,
            @JsonFormat(pattern = "HH:mm") LocalTime time,
            Consultorio office,
            String patientName,
            String documentNumber,
            boolean additional
    ) {
        static Visit of(Appointment appointment) {
            return new Visit(
                    appointment.id(),
                    appointment.time(),
                    appointment.consultorio(),
                    appointment.patientName(),
                    appointment.cedula(),
                    appointment.additional()
            );
        }
    }
}
