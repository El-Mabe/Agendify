package com.ocnilentes.mediagenda.modules.appointment.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ocnilentes.mediagenda.modules.appointment.application.ScheduleExceptionService.SaveCommand;
import com.ocnilentes.mediagenda.modules.appointment.domain.exception.ScheduleExceptionConflictException;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleException;
import com.ocnilentes.mediagenda.modules.appointment.outbound.memory.InMemoryAppointmentRepository;
import com.ocnilentes.mediagenda.modules.appointment.outbound.memory.InMemoryScheduleExceptionRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class ScheduleExceptionServiceTest {

    private static final ZoneId ZONE = ZoneId.of("America/Bogota");
    // Martes 1 de diciembre de 2026.
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final LocalDate WEDNESDAY = LocalDate.of(2026, 12, 2);
    private static final LocalDate SATURDAY = LocalDate.of(2026, 12, 5);
    private static final LocalTime T7 = LocalTime.of(7, 0);
    private static final LocalTime T12 = LocalTime.of(12, 0);
    private static final LocalTime T13 = LocalTime.of(13, 0);
    private static final LocalTime T15 = LocalTime.of(15, 0);

    private InMemoryAppointmentRepository appointments;
    private ScheduleExceptionService service;

    @BeforeEach
    void setUp() {
        appointments = new InMemoryAppointmentRepository();
        Clock clock = Clock.fixed(ZonedDateTime.of(TODAY, LocalTime.of(10, 0), ZONE).toInstant(), ZONE);
        service = new ScheduleExceptionService(new InMemoryScheduleExceptionRepository(), appointments, clock);
    }

    private static SaveCommand command(LocalDate date, LocalDate endDate, LocalTime start, LocalTime end,
                                       LocalTime lunchStart, LocalTime lunchEnd) {
        return new SaveCommand(date, endDate, Consultorio.A, start, end, lunchStart, lunchEnd, " Cirugía ", "u-1");
    }

    private static void assertCode(String code, Executable action) {
        assertEquals(code, assertThrows(ApiException.class, action).getCode());
    }

    private void book(String id, LocalDate date, LocalTime time, Consultorio office) {
        appointments.save(new Appointment(id, date, time, office, "Paciente", id, "573001112233", null, null));
    }

    @Test
    void savesAndReplacesTheSameDayKeepingTheId() {
        ScheduleException first = service.save(command(WEDNESDAY, null, T7, T15, T12, T13)).getFirst();
        assertEquals("Cirugía", first.reason());
        assertEquals("u-1", first.updatedBy());

        ScheduleException second = service.save(command(WEDNESDAY, null, T7, T15, null, null)).getFirst();
        assertEquals(first.id(), second.id());
        assertEquals(List.of(second), service.list(WEDNESDAY, WEDNESDAY));
        assertTrue(second.slots().contains(T12));
    }

    @Test
    void rangeSkipsSundaysAndHolidays() {
        // Domingo 6; martes 8 es festivo (Inmaculada Concepción).
        assertEquals(List.of(SATURDAY, SATURDAY.plusDays(2), SATURDAY.plusDays(4)),
                service.save(command(SATURDAY, SATURDAY.plusDays(4), T7, T15, T12, T13)).stream()
                        .map(ScheduleException::date).toList());
        assertCode("CLINIC_CLOSED",
                () -> service.save(command(SATURDAY.plusDays(1), null, T7, T15, null, null)));
    }

    @Test
    void conflictListsAppointmentsLeftOutsideAndSavesNothing() {
        book("in", WEDNESDAY, LocalTime.of(14, 40), Consultorio.A);
        book("late", WEDNESDAY, LocalTime.of(16, 0), Consultorio.A);
        book("other", WEDNESDAY, LocalTime.of(16, 0), Consultorio.B);

        ScheduleExceptionConflictException exception = assertThrows(ScheduleExceptionConflictException.class,
                () -> service.save(command(WEDNESDAY, null, T7, T15, T12, T13)));
        assertEquals(List.of("late"), exception.conflicts().stream().map(Appointment::id).toList());
        assertTrue(service.list(TODAY, WEDNESDAY).isEmpty());
    }

    @Test
    void withoutOfficeSavesBothKeepingIdsOrNothingAtAll() {
        SaveCommand both = new SaveCommand(WEDNESDAY, null, null, T7, T15, T12, T13, null, "u-1");
        book("late-b", WEDNESDAY, LocalTime.of(16, 0), Consultorio.B);
        assertEquals(List.of("late-b"), assertThrows(ScheduleExceptionConflictException.class,
                () -> service.save(both)).conflicts().stream().map(Appointment::id).toList());
        assertTrue(service.list(WEDNESDAY, WEDNESDAY).isEmpty());

        appointments.delete(appointments.findById("late-b").orElseThrow());
        String idA = service.save(command(WEDNESDAY, null, T7, T13, null, null)).getFirst().id();
        List<ScheduleException> saved = service.save(both);
        assertEquals(List.of(Consultorio.A, Consultorio.B),
                saved.stream().map(ScheduleException::consultorio).toList());
        assertEquals(idA, saved.getFirst().id());
        assertEquals(saved, service.list(WEDNESDAY, WEDNESDAY));
    }

    @Test
    void additionalAppointmentsNeverPreventAChange() {
        appointments.save(new Appointment("extra", WEDNESDAY, LocalTime.of(18, 0), Consultorio.A, "Paciente",
                "1000000001", "573001112233", null, null, true));
        String id = service.save(command(WEDNESDAY, null, T7, T15, T12, T13)).getFirst().id();
        assertTrue(service.delete(id));
    }

    @Test
    void deleteFailsWhileAnAppointmentNeedsTheSpecialHours() {
        String id = service.save(command(WEDNESDAY, null, T7, T15, T12, T13)).getFirst().id();
        book("early", WEDNESDAY, T7, Consultorio.A);
        assertThrows(ScheduleExceptionConflictException.class, () -> service.delete(id));
        assertEquals(1, service.list(WEDNESDAY, WEDNESDAY).size());

        appointments.delete(appointments.findById("early").orElseThrow());
        assertTrue(service.delete(id));
        assertFalse(service.delete(id));
    }

    @Test
    void validatesDatesAndTimes() {
        assertCode("PAST_DATE", () -> service.save(command(TODAY.minusDays(1), null, T7, T15, null, null)));
        assertCode("INVALID_RANGE", () -> service.save(command(SATURDAY, WEDNESDAY, T7, T15, null, null)));
        assertCode("EXCEPTION_RANGE_TOO_LARGE",
                () -> service.save(command(WEDNESDAY, WEDNESDAY.plusDays(92), T7, T15, null, null)));
        assertCode("INVALID_SCHEDULE_TIME", () -> service.save(command(WEDNESDAY, null, T7, null, null, null)));
        assertCode("INVALID_SCHEDULE_TIME", () -> service.save(command(WEDNESDAY, null, T15, T7, null, null)));
        assertCode("INVALID_SCHEDULE_TIME",
                () -> service.save(command(WEDNESDAY, null, LocalTime.of(7, 10), T15, null, null)));
        assertCode("INVALID_LUNCH_TIME", () -> service.save(command(WEDNESDAY, null, T7, T15, T12, null)));
        assertCode("INVALID_LUNCH_TIME", () -> service.save(command(WEDNESDAY, null, T7, T15, T13, T15)));
        assertCode("INVALID_LUNCH_TIME",
                () -> service.save(command(WEDNESDAY, null, T7, T15, LocalTime.of(12, 10), T13)));
    }
}
