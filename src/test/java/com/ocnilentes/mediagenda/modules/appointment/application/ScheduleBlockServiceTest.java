package com.ocnilentes.mediagenda.modules.appointment.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ocnilentes.mediagenda.modules.appointment.domain.exception.ScheduleBlockConflictException;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleBlock;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleException;
import com.ocnilentes.mediagenda.modules.appointment.outbound.memory.InMemoryAppointmentRepository;
import com.ocnilentes.mediagenda.modules.appointment.outbound.memory.InMemoryScheduleBlockRepository;
import com.ocnilentes.mediagenda.modules.appointment.outbound.memory.InMemoryScheduleExceptionRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import org.junit.jupiter.api.function.Executable;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ScheduleBlockServiceTest {

    private static final ZoneId ZONE = ZoneId.of("America/Bogota");
    // Martes 1 de diciembre de 2026, 10:00 en Bogotá.
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final LocalDate WEDNESDAY = LocalDate.of(2026, 12, 2);
    private static final LocalDate SATURDAY = LocalDate.of(2026, 12, 5);
    private static final LocalDate SUNDAY = LocalDate.of(2026, 12, 6);

    private InMemoryAppointmentRepository appointments;
    private InMemoryScheduleBlockRepository blocks;
    private InMemoryScheduleExceptionRepository exceptions;
    private ScheduleBlockService service;

    @BeforeEach
    void setUp() {
        appointments = new InMemoryAppointmentRepository();
        blocks = new InMemoryScheduleBlockRepository();
        exceptions = new InMemoryScheduleExceptionRepository();
        Clock clock = Clock.fixed(ZonedDateTime.of(TODAY, LocalTime.of(10, 0), ZONE).toInstant(), ZONE);
        service = new ScheduleBlockService(blocks, appointments, exceptions, clock);
    }

    private static ScheduleBlockService.CreateCommand command(
            LocalDate date, LocalDate endDate, LocalTime start, LocalTime end, Consultorio consultorio
    ) {
        return new ScheduleBlockService.CreateCommand(date, endDate, start, end, consultorio, "  Capacitación  ", "u-reception");
    }

    private static void assertCode(String code, Executable action) {
        assertEquals(code, assertThrows(ApiException.class, action).getCode());
    }

    private void book(LocalDate date, LocalTime time, Consultorio consultorio, String cedula) {
        appointments.save(new Appointment(
                "apt-" + cedula, date, time, consultorio, "Paciente " + cedula, cedula, "57300" + cedula, null, null
        ));
    }

    @Test
    void createsFullDayBlockForBothConsultorios() {
        List<ScheduleBlock> created = service.create(command(WEDNESDAY, null, null, null, null));

        assertEquals(1, created.size());
        ScheduleBlock block = created.get(0);
        assertTrue(block.isFullDay());
        assertNull(block.consultorio());
        assertEquals("Capacitación", block.reason());
        assertEquals("u-reception", block.createdBy());
        assertEquals(1, service.list(TODAY, WEDNESDAY).size());
    }

    @Test
    void dateRangeCreatesOneBlockPerDaySkippingSundays() {
        List<ScheduleBlock> created = service.create(command(SATURDAY, SUNDAY.plusDays(1), null, null, null));

        assertEquals(List.of(SATURDAY, SUNDAY.plusDays(1)), created.stream().map(ScheduleBlock::date).toList());
    }

    @Test
    void rejectsPastDates() {
        assertCode("PAST_DATE", () -> service.create(command(TODAY.minusDays(1), null, null, null, null)));
    }

    @Test
    void rejectsEndDateBeforeDateAndTooLongRanges() {
        assertCode("INVALID_RANGE", () -> service.create(command(SATURDAY, WEDNESDAY, null, null, null)));
        assertCode("BLOCK_RANGE_TOO_LARGE",
                () -> service.create(command(WEDNESDAY, WEDNESDAY.plusDays(ScheduleBlockService.MAX_DAYS_PER_REQUEST),
                        null, null, null)));
    }

    @Test
    void rejectsInvalidTimes() {
        assertCode("INVALID_BLOCK_TIME",
                () -> service.create(command(WEDNESDAY, null, LocalTime.of(10, 0), null, null)));
        assertCode("INVALID_BLOCK_TIME",
                () -> service.create(command(WEDNESDAY, null, LocalTime.of(11, 0), LocalTime.of(10, 0), null)));
        assertCode("INVALID_BLOCK_TIME",
                () -> service.create(command(WEDNESDAY, null, LocalTime.of(10, 10), LocalTime.of(11, 0), null)));
    }

    @Test
    void rejectsRangeOutsideConsultorioHours() {
        // A atiende 8-12 y 13-17 entre semana: 17:00-18:00 no tiene horarios de A.
        assertCode("NOTHING_TO_BLOCK",
                () -> service.create(command(WEDNESDAY, null, LocalTime.of(17, 0), LocalTime.of(18, 0), Consultorio.A)));
        // Pero B sí atiende a esa hora.
        assertEquals(1, service.create(
                command(WEDNESDAY, null, LocalTime.of(17, 0), LocalTime.of(18, 0), Consultorio.B)).size());
    }

    @Test
    void canBlockHoursThatOnlyExistInTheSpecialSchedule() {
        exceptions.saveAll(List.of(new ScheduleException(
                "ex-1", WEDNESDAY, Consultorio.A, LocalTime.of(7, 0), LocalTime.of(15, 0),
                null, null, null, null, null
        )));
        assertEquals(1, service.create(
                command(WEDNESDAY, null, LocalTime.of(7, 0), LocalTime.of(8, 0), Consultorio.A)).size());
    }

    @Test
    void rejectsSundayOnly() {
        assertCode("NOTHING_TO_BLOCK", () -> service.create(command(SUNDAY, null, null, null, null)));
    }

    @Test
    void conflictListsAppointmentsInsideTheBlockAndSavesNothing() {
        book(WEDNESDAY, LocalTime.of(10, 0), Consultorio.A, "1001");
        book(WEDNESDAY, LocalTime.of(10, 20), Consultorio.B, "1002");
        book(WEDNESDAY, LocalTime.of(11, 0), Consultorio.A, "1003"); // fuera del rango (fin exclusivo)

        ScheduleBlockConflictException exception = assertThrows(ScheduleBlockConflictException.class,
                () -> service.create(command(WEDNESDAY, null, LocalTime.of(10, 0), LocalTime.of(11, 0), null)));

        assertEquals(List.of("apt-1001", "apt-1002"),
                exception.conflicts().stream().map(Appointment::id).toList());
        assertTrue(service.list(TODAY, WEDNESDAY).isEmpty());
    }

    @Test
    void appointmentInOtherConsultorioIsNotAConflict() {
        book(WEDNESDAY, LocalTime.of(10, 0), Consultorio.B, "1001");

        assertEquals(1, service.create(command(WEDNESDAY, null, null, null, Consultorio.A)).size());
    }

    @Test
    void deleteRemovesBlockAndReportsMissingOnes() {
        ScheduleBlock block = service.create(command(WEDNESDAY, null, null, null, null)).get(0);

        assertTrue(service.delete(block.id()));
        assertFalse(service.delete(block.id()));
        assertTrue(service.list(TODAY, WEDNESDAY).isEmpty());
    }

    @Test
    void rejectsTooLongReason() {
        assertCode("REASON_TOO_LONG", () -> service.create(new ScheduleBlockService.CreateCommand(
                WEDNESDAY, null, null, null, null, "x".repeat(ScheduleBlockService.MAX_REASON_LENGTH + 1), "u-1")));
    }

    @Test
    void listRejectsInvertedOrHugeRanges() {
        assertCode("INVALID_RANGE", () -> service.list(SATURDAY, WEDNESDAY));
        assertCode("BLOCK_RANGE_TOO_LARGE",
                () -> service.list(TODAY, TODAY.plusDays(ScheduleBlockService.MAX_LIST_DAYS)));
    }
}
