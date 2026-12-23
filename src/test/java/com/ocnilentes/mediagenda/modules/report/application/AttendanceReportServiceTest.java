package com.ocnilentes.mediagenda.modules.report.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import com.ocnilentes.mediagenda.modules.report.application.AttendanceReportService.Period;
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
    private AttendanceReportService service;

    @BeforeEach
    void setUp() {
        PanelAppointmentRepository repository = mock(PanelAppointmentRepository.class);
        when(repository.findActiveBetween(any(), any(), isNull())).thenAnswer(call -> stored.stream()
                .filter(item -> !item.appointment().date().isBefore(call.getArgument(0))
                        && !item.appointment().date().isAfter(call.getArgument(1)))
                .toList());
        service = new AttendanceReportService(repository, CLOCK);
    }

    private void add(String id, LocalDate date, String time, Consultorio office, String attendance, boolean additional) {
        stored.add(new PanelAppointment(new Appointment(id, date, LocalTime.parse(time), office, "Paciente " + id,
                "1000000001", "573001112233", attendance, null, additional), null, AppointmentOrigin.MANUAL));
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
        assertEquals(new Totals(2, 1, 1, 1, 2), report.totals());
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
        assertEquals(new Totals(1, 1, 0, 0, 0), year.buckets().get(1).totals());
        assertEquals(new Totals(2, 2, 0, 1, 0), year.totals());
    }
}
