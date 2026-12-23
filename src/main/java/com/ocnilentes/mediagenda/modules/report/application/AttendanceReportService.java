package com.ocnilentes.mediagenda.modules.report.application;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.AppointmentOrigin;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.IntStream;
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

        List<Entry> entries = entries(from, to, now);
        boolean daily = effective == Period.DAY;
        return new AttendanceReport(
                effective,
                from,
                to,
                Totals.of(entries),
                daily ? null : previous(effective, from, to, now),
                daily ? List.of() : buckets(effective, from, to, entries),
                daily ? List.of() : hours(entries),
                daily ? visits(entries, Outcome.ATTENDED) : List.of(),
                daily ? visits(entries, Outcome.UNRESOLVED) : List.of()
        );
    }

    private List<Entry> entries(LocalDate from, LocalDate to, LocalDateTime now) {
        List<PanelAppointment> active = appointmentRepository.findActiveBetween(from, to, null);
        List<Entry> entries = new ArrayList<>();
        // Reprogramar es cancelar y volver a agendar: si el paciente conserva otra cita ese día, no canceló.
        Set<String> seen = new HashSet<>();
        for (PanelAppointment item : active) {
            entries.add(new Entry(item, outcome(item.appointment(), now)));
            seen.add(patientDay(item.appointment()));
        }
        LocalDate today = now.toLocalDate();
        for (PanelAppointment item : appointmentRepository.findCancelledBetween(from, to)) {
            // Las de días que no han llegado se cuentan cuando llegue su fecha, como las demás.
            if (!item.appointment().date().isAfter(today) && seen.add(patientDay(item.appointment()))) {
                entries.add(new Entry(item, Outcome.CANCELLED));
            }
        }
        return entries;
    }

    private static String patientDay(Appointment appointment) {
        String patient = appointment.cedula() == null ? appointment.id() : appointment.cedula();
        return appointment.date() + "|" + patient;
    }

    /**
     * The period before. While the current one is still running, only its equivalent stretch counts (up to the
     * same day and time), so an unfinished month is not compared with a whole one.
     */
    private Previous previous(Period period, LocalDate from, LocalDate to, LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        if (from.isAfter(today)) {
            return null;
        }
        boolean running = !to.isBefore(today);
        LocalDate previousFrom = switch (period) {
            case DAY -> from.minusDays(1);
            case WEEK -> from.minusWeeks(1);
            case MONTH -> from.minusMonths(1);
            case YEAR -> from.minusYears(1);
        };
        LocalDate previousTo;
        if (running) {
            previousTo = switch (period) {
                case DAY -> today.minusDays(1);
                case WEEK -> today.minusWeeks(1);
                case MONTH -> today.minusMonths(1);
                case YEAR -> today.minusYears(1);
            };
        } else {
            previousTo = period == Period.WEEK ? to.minusWeeks(1) : from.minusDays(1);
        }
        LocalDateTime limit = running ? previousTo.atTime(now.toLocalTime()) : previousTo.atTime(LocalTime.MAX);
        int attended = (int) appointmentRepository.findActiveBetween(previousFrom, previousTo, null).stream()
                .map(PanelAppointment::appointment)
                .filter(item -> !LocalDateTime.of(item.date(), item.time()).isAfter(limit))
                .filter(item -> outcome(item, now) == Outcome.ATTENDED)
                .count();
        return new Previous(previousFrom, previousTo, attended);
    }

    /** One row per day, or per month in the yearly report. */
    private static List<Bucket> buckets(Period period, LocalDate from, LocalDate to, List<Entry> entries) {
        List<Bucket> buckets = new ArrayList<>();
        LocalDate start = from;
        while (!start.isAfter(to)) {
            LocalDate first = start;
            LocalDate next = period == Period.YEAR ? start.plusMonths(1) : start.plusDays(1);
            buckets.add(new Bucket(first, Totals.of(entries.stream()
                    .filter(entry -> !entry.date().isBefore(first) && entry.date().isBefore(next))
                    .toList())));
            start = next;
        }
        return buckets;
    }

    /** Patients who attended by hour of the appointment, from the first to the last hour with patients. */
    private static List<HourCount> hours(List<Entry> entries) {
        int[] counts = new int[24];
        entries.stream()
                .filter(entry -> entry.outcome() == Outcome.ATTENDED)
                .forEach(entry -> counts[entry.item().appointment().time().getHour()]++);
        int first = 0;
        int last = 23;
        while (first <= last && counts[first] == 0) {
            first++;
        }
        while (last >= first && counts[last] == 0) {
            last--;
        }
        return IntStream.rangeClosed(first, last).mapToObj(hour -> new HourCount(hour, counts[hour])).toList();
    }

    private static List<Visit> visits(List<Entry> entries, Outcome outcome) {
        return entries.stream()
                .filter(entry -> entry.outcome() == outcome)
                .map(entry -> Visit.of(entry.item().appointment()))
                .toList();
    }

    private static Outcome outcome(Appointment appointment, LocalDateTime now) {
        AttendanceStatus status = AttendanceStatus.parse(appointment.asistencia()).orElse(null);
        if (status == AttendanceStatus.ASISTIO) {
            return Outcome.ATTENDED;
        }
        if (status == AttendanceStatus.NO_ASISTIO) {
            return Outcome.ABSENT;
        }
        if (status == AttendanceStatus.CANCELO) {
            return appointment.date().isAfter(now.toLocalDate()) ? Outcome.UPCOMING : Outcome.CANCELLED;
        }
        return LocalDateTime.of(appointment.date(), appointment.time()).isAfter(now)
                ? Outcome.UPCOMING
                : Outcome.UNRESOLVED;
    }

    private enum Outcome {
        ATTENDED,
        ABSENT,
        CANCELLED,
        /** Its time already passed and nobody recorded whether the patient attended. */
        UNRESOLVED,
        UPCOMING
    }

    private record Entry(PanelAppointment item, Outcome outcome) {

        LocalDate date() {
            return item.appointment().date();
        }
    }

    /**
     * @param previous   null for DAY and for periods that have not started
     * @param buckets    one per day (WEEK, MONTH) or month (YEAR); empty for DAY
     * @param hours      attended patients by hour; empty for DAY
     * @param patients   who attended; only for DAY
     * @param unresolved appointments still without a final attendance; only for DAY
     */
    public record AttendanceReport(
            Period period,
            LocalDate from,
            LocalDate to,
            Totals totals,
            Previous previous,
            List<Bucket> buckets,
            List<HourCount> hours,
            List<Visit> patients,
            List<Visit> unresolved
    ) {
    }

    /** `officeA`, `officeB`, `additional` and `whatsapp` are parts of `attended`; the rest are not. */
    public record Totals(
            int attended,
            int officeA,
            int officeB,
            int additional,
            int whatsapp,
            int absent,
            int cancelled,
            int unresolved
    ) {

        static Totals of(List<Entry> entries) {
            List<PanelAppointment> attended = entries.stream()
                    .filter(entry -> entry.outcome() == Outcome.ATTENDED)
                    .map(Entry::item)
                    .toList();
            int officeA = count(attended, item -> item.appointment().consultorio() == Consultorio.A);
            return new Totals(
                    attended.size(),
                    officeA,
                    attended.size() - officeA,
                    count(attended, item -> item.appointment().additional()),
                    count(attended, item -> item.origin() == AppointmentOrigin.BOT),
                    count(entries, entry -> entry.outcome() == Outcome.ABSENT),
                    count(entries, entry -> entry.outcome() == Outcome.CANCELLED),
                    count(entries, entry -> entry.outcome() == Outcome.UNRESOLVED)
            );
        }

        private static <T> int count(List<T> items, Predicate<T> condition) {
            return (int) items.stream().filter(condition).count();
        }
    }

    public record Previous(LocalDate from, LocalDate to, int attended) {
    }

    public record Bucket(LocalDate from, Totals totals) {
    }

    public record HourCount(int hour, int attended) {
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
