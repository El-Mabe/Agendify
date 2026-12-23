package com.ocnilentes.mediagenda.modules.report.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.AppointmentOrigin;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.PanelAppointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.PanelAppointmentRepository;
import com.ocnilentes.mediagenda.modules.report.application.AttendanceReportService.AttendanceReport;
import com.ocnilentes.mediagenda.modules.report.application.AttendanceReportService.HourCount;
import com.ocnilentes.mediagenda.modules.report.application.AttendanceReportService.Period;
import com.ocnilentes.mediagenda.modules.report.application.AttendanceReportService.Previous;
import com.ocnilentes.mediagenda.modules.report.application.AttendanceReportService.Totals;
import com.ocnilentes.mediagenda.modules.report.application.AttendanceReportService.Visit;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AttendanceReportServiceTest {

    // Miércoles 2 de diciembre de 2026, 10:00 en Bogotá.
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-02T15:00:00Z"), ZoneId.of("UTC"));

    private final List<PanelAppointment> stored = new ArrayList<>();
    private final List<PanelAppointment> cancelled = new ArrayList<>();
    private AttendanceReportService service;

    @BeforeEach
    void setUp() {
        PanelAppointmentRepository repository = mock(PanelAppointmentRepository.class);
        when(repository.findActiveBetween(any(), any(), isNull())).thenAnswer(call -> stored.stream()
                .filter(item -> !item.appointment().date().isBefore(call.getArgument(0))
                        && !item.appointment().date().isAfter(call.getArgument(1)))
                .toList());
        when(repository.findCancelledBetween(any(), any())).thenAnswer(call -> cancelled.stream()
                .filter(item -> !item.appointment().date().isBefore(call.getArgument(0))
                        && !item.appointment().date().isAfter(call.getArgument(1)))
                .toList());
        service = new AttendanceReportService(repository, CLOCK);
    }

    private void add(String id, LocalDate date, String time, Consultorio office, String attendance, boolean additional) {
        stored.add(new PanelAppointment(new Appointment(id, date, LocalTime.parse(time), office, "Paciente " + id,
                "1000000001", "573001112233", attendance, null, additional), null, AppointmentOrigin.MANUAL));
    }

    private void addCancelled(String id, LocalDate date, String cedula) {
        cancelled.add(new PanelAppointment(new Appointment(id, date, LocalTime.of(8, 0), Consultorio.A, "Paciente " + id,
                cedula, "573001112233", null, null), null, AppointmentOrigin.BOT));
    }

    @Test
    void reschedulingTheSameDayIsNotACancellation() {
        add("kept", TODAY, "09:00", Consultorio.A, "ASISTIO", false);
        addCancelled("moved", TODAY, "1000000001");
        addCancelled("gone", TODAY, "1000000002");
        addCancelled("gone-again", TODAY, "1000000002");

        assertEquals(new Totals(1, 1, 0, 0, 0, 0, 1, 0), service.report(Period.DAY, TODAY).totals());
    }

    @Test
    void cancellationsOfDaysThatHaveNotComeDoNotCountYet() {
        addCancelled("today", TODAY, "1000000001");
        addCancelled("tomorrow", TODAY.plusDays(1), "1000000002");
        add("marked", TODAY.plusDays(2), "09:00", Consultorio.A, "CANCELO", false);

        AttendanceReport report = service.report(Period.WEEK, TODAY);

        assertEquals(1, report.totals().cancelled());
        assertEquals(0, report.buckets().get(3).totals().cancelled());
    }

    @Test
    void anUnfinishedMonthIsComparedWithTheSameStretchOfThePreviousOne() {
        add("before", LocalDate.of(2026, 11, 2), "10:00", Consultorio.A, "ASISTIO", false);
        // Después de la misma hora y del mismo día: todavía no se compara.
        add("same-day-later", LocalDate.of(2026, 11, 2), "10:20", Consultorio.A, "ASISTIO", false);
        add("later", LocalDate.of(2026, 11, 20), "08:00", Consultorio.A, "ASISTIO", false);

        assertEquals(new Previous(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 2), 1),
                service.report(Period.MONTH, TODAY).previous());
        assertEquals(new Previous(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31), 0),
                service.report(Period.MONTH, LocalDate.of(2026, 11, 15)).previous());
        assertNull(service.report(Period.DAY, TODAY).previous());
        assertNull(service.report(Period.YEAR, LocalDate.of(2027, 1, 1)).previous());
    }

    @Test
    void hoursGoFromTheFirstToTheLastWithPatients() {
        add("a", TODAY, "08:20", Consultorio.A, "ASISTIO", false);
        add("b", TODAY, "08:40", Consultorio.B, "ASISTIO", false);
        add("c", TODAY.minusDays(1), "10:00", Consultorio.A, "ASISTIO", false);
        add("d", TODAY.minusDays(1), "15:00", Consultorio.A, "NO ASISTIO", false);

        assertEquals(List.of(new HourCount(8, 2), new HourCount(9, 0), new HourCount(10, 1)),
                service.report(Period.WEEK, TODAY).hours());
        assertTrue(service.report(Period.YEAR, LocalDate.of(2025, 1, 1)).hours().isEmpty());
    }

    @Test
    void dayListsWhoAttendedAndWhatIsStillUnresolved() {
        add("a", TODAY, "07:00", Consultorio.A, "ASISTIO", true);
        // La hoja pudo guardarla con tilde.
        add("b", TODAY, "09:00", Consultorio.B, "Asistió", false);
        add("absent", TODAY, "08:00", Consultorio.A, "NO ASISTIO", false);
        add("cancelled", TODAY, "08:20", Consultorio.A, "CANCELO", false);
        add("arrived", TODAY, "09:40", Consultorio.A, "LLEGO", false);
        add("blank", TODAY, "10:00", Consultorio.A, null, false);
        // Aún no es su hora: no está pendiente.
        add("later", TODAY, "10:20", Consultorio.A, "CONFIRMO", false);

        AttendanceReport report = service.report(null, null);

        assertEquals(Period.DAY, report.period());
        assertEquals(new Totals(2, 1, 1, 1, 0, 1, 1, 2), report.totals());
        assertEquals(List.of("a", "b"), report.patients().stream().map(Visit::id).toList());
        assertEquals(List.of("arrived", "blank"), report.unresolved().stream().map(Visit::id).toList());
        assertTrue(report.buckets().isEmpty());
    }

    @Test
    void weekGoesFromMondayToSaturday() {
        add("mon", LocalDate.of(2026, 11, 30), "08:00", Consultorio.A, "ASISTIO", false);
        add("sat", LocalDate.of(2026, 12, 5), "08:00", Consultorio.B, "ASISTIO", false);
        add("next", LocalDate.of(2026, 12, 7), "08:00", Consultorio.A, "ASISTIO", false);

        AttendanceReport report = service.report(Period.WEEK, LocalDate.of(2026, 12, 6));

        assertEquals(LocalDate.of(2026, 11, 30), report.from());
        assertEquals(LocalDate.of(2026, 12, 5), report.to());
        assertEquals(6, report.buckets().size());
        assertEquals(2, report.totals().attended());
        assertEquals(1, report.buckets().getLast().totals().officeB());
        assertTrue(report.patients().isEmpty());
    }

    @Test
    void monthHasOneRowPerDayAndYearOnePerMonth() {
        add("feb", LocalDate.of(2028, 2, 29), "08:00", Consultorio.A, "ASISTIO", false);
        add("dec", LocalDate.of(2028, 12, 30), "08:00", Consultorio.A, "ASISTIO", true);

        AttendanceReport month = service.report(Period.MONTH, LocalDate.of(2028, 2, 10));
        assertEquals(29, month.buckets().size());
        assertEquals(1, month.buckets().getLast().totals().attended());

        AttendanceReport year = service.report(Period.YEAR, LocalDate.of(2028, 5, 5));
        assertEquals(12, year.buckets().size());
        assertEquals(LocalDate.of(2028, 2, 1), year.buckets().get(1).from());
        assertEquals(new Totals(1, 1, 0, 0, 0, 0, 0, 0), year.buckets().get(1).totals());
        assertEquals(new Totals(2, 2, 0, 1, 0, 0, 0, 0), year.totals());
    }
}
