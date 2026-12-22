package com.ocnilentes.mediagenda.modules.appointment.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.ocnilentes.mediagenda.modules.appointment.domain.exception.AppointmentException;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.AppointmentEventType;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.AttendanceStatus;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ColombianHolidays;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleBlock;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleException;
import com.ocnilentes.mediagenda.modules.appointment.outbound.memory.InMemoryAppointmentRepository;
import com.ocnilentes.mediagenda.modules.appointment.outbound.memory.InMemoryScheduleBlockRepository;
import com.ocnilentes.mediagenda.modules.appointment.outbound.memory.InMemoryScheduleExceptionRepository;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AppointmentServiceTest {

    private static final ZoneId ZONE = ZoneId.of("America/Bogota");

    private InMemoryAppointmentRepository repository;
    private AppointmentEventService appointmentEventService;
    private AppointmentSheetSyncService appointmentSheetSyncService;
    private InMemoryScheduleBlockRepository blockRepository;
    private InMemoryScheduleExceptionRepository exceptionRepository;
    private AppointmentService appointmentService;

    @BeforeEach
    void setUp() {
        repository = new InMemoryAppointmentRepository();
        blockRepository = new InMemoryScheduleBlockRepository();
        exceptionRepository = new InMemoryScheduleExceptionRepository();
        appointmentEventService = mock(AppointmentEventService.class);
        appointmentSheetSyncService = mock(AppointmentSheetSyncService.class);
        appointmentService = new AppointmentService(
                repository,
                appointmentEventService,
                appointmentSheetSyncService,
                blockRepository,
                exceptionRepository
        );
    }

    private void block(LocalDate date, LocalTime start, LocalTime end, Consultorio consultorio) {
        blockRepository.saveAll(List.of(new ScheduleBlock(
                UUID.randomUUID().toString(), date, start, end, consultorio, "test", Instant.now()
        )));
    }

    @Test
    void specialHoursReplaceTheRegularOnesForThatOfficeAndDay() {
        LocalDate date = nextMondayToFriday(LocalDate.now(ZONE).plusDays(1));
        exceptionRepository.saveAll(List.of(new ScheduleException(
                "ex-1", date, Consultorio.A, LocalTime.of(7, 0), LocalTime.of(15, 0),
                LocalTime.of(12, 0), LocalTime.of(13, 0), null, Instant.now(), null
        )));
        block(date, null, null, Consultorio.B);

        List<LocalTime> times = appointmentService.listAvailableTimes(date);
        assertEquals(LocalTime.of(7, 0), times.getFirst());
        assertEquals(LocalTime.of(14, 40), times.getLast());
        assertFalse(times.contains(LocalTime.of(12, 20)));

        Appointment booked = appointmentService.schedule(
                "573001112233", "Ana Perez", "1000000001", date, LocalTime.of(7, 0));
        assertEquals(Consultorio.A, booked.consultorio());

        // Un bloqueo manda sobre el horario especial.
        block(date, LocalTime.of(7, 0), LocalTime.of(8, 0), Consultorio.A);
        assertEquals(LocalTime.of(8, 0), appointmentService.listAvailableTimes(date).getFirst());
    }

    @Test
    void fullDayBlockForBothConsultoriosHidesTheDate() {
        LocalDate date = nextWeekday(LocalDate.now(ZONE).plusDays(1));
        assertTrue(appointmentService.listAvailableDates().contains(date));

        block(date, null, null, null);

        assertFalse(appointmentService.listAvailableDates().contains(date));
        assertTrue(appointmentService.listAvailableTimes(date).isEmpty());
    }

    @Test
    void fullDayBlockForOneConsultorioKeepsTheOther() {
        LocalDate date = nextMondayToFriday(LocalDate.now(ZONE).plusDays(1));
        block(date, null, null, Consultorio.A);

        List<LocalTime> times = appointmentService.listAvailableTimes(date);
        // 08:00 solo lo ofrece A entre semana; 17:40 solo B.
        assertFalse(times.contains(LocalTime.of(8, 0)));
        assertTrue(times.contains(LocalTime.of(17, 40)));
        assertTrue(appointmentService.listAvailableDates().contains(date));
    }

    @Test
    void timeRangeBlockHidesOnlyThoseSlotsAndEndIsExclusive() {
        LocalDate date = nextMondayToFriday(LocalDate.now(ZONE).plusDays(1));
        block(date, LocalTime.of(10, 0), LocalTime.of(11, 0), null);

        List<LocalTime> times = appointmentService.listAvailableTimes(date);
        assertFalse(times.contains(LocalTime.of(10, 0)));
        assertFalse(times.contains(LocalTime.of(10, 20)));
        assertFalse(times.contains(LocalTime.of(10, 40)));
        assertTrue(times.contains(LocalTime.of(9, 40)));
        assertTrue(times.contains(LocalTime.of(11, 0)));
    }

    @Test
    void scheduleRejectsBlockedTime() {
        LocalDate date = nextMondayToFriday(LocalDate.now(ZONE).plusDays(1));
        block(date, LocalTime.of(10, 0), LocalTime.of(10, 20), null);

        assertThrows(AppointmentException.class, () -> appointmentService.schedule(
                "573000000001", "Paciente Uno", "1001001001", date, LocalTime.of(10, 0)
        ));
    }

    @Test
    void scheduleNeverAssignsBlockedConsultorio() {
        LocalDate date = nextMondayToFriday(LocalDate.now(ZONE).plusDays(1));
        // 10:00 lo ofrecen A y B; sin bloqueo el primero va a A.
        block(date, LocalTime.of(10, 0), LocalTime.of(10, 20), Consultorio.A);

        Appointment appointment = appointmentService.schedule(
                "573000000001", "Paciente Uno", "1001001001", date, LocalTime.of(10, 0)
        );
        assertEquals(Consultorio.B, appointment.consultorio());
    }

    private LocalDate nextMondayToFriday(LocalDate start) {
        LocalDate date = start;
        while (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            date = date.plusDays(1);
        }
        return date;
    }

    @Test
    void shouldListAvailableDatesExcludingTodayAndSunday() {
        List<LocalDate> dates = appointmentService.listAvailableDates();
        assertFalse(dates.isEmpty());
        assertTrue(dates.size() <= 10);

        LocalDate today = LocalDate.now(ZONE);
        for (LocalDate date : dates) {
            assertTrue(date.isAfter(today));
            assertTrue(date.getDayOfWeek() != DayOfWeek.SUNDAY);
        }
    }

    @Test
    void shouldAssignConsultorioWithFewerAppointments() {
        LocalDate date = nextWeekday(LocalDate.now(ZONE).plusDays(1));
        LocalTime time = LocalTime.of(10, 0);

        Appointment first = appointmentService.schedule(
                "573000000001", "Paciente Uno", "1001001001", date, time
        );
        assertEquals(Consultorio.A, first.consultorio());
        assertEquals("1001001001", first.cedula());
        verify(appointmentEventService).record(any(), eq(AppointmentEventType.SCHEDULED), eq("573000000001"));

        Appointment second = appointmentService.schedule(
                "573000000002", "Paciente Dos", "1001001002", date, time
        );
        assertEquals(Consultorio.B, second.consultorio());
    }

    @Test
    void shouldCancelByCedulaAndRecordEvent() {
        LocalDate date = nextWeekday(LocalDate.now(ZONE).plusDays(1));
        Appointment scheduled = appointmentService.schedule(
                "573043370408",
                "Julian",
                "1234567890",
                date,
                LocalTime.of(9, 0)
        );

        appointmentService.cancel(scheduled.id(), "1234567890");
        assertTrue(appointmentService.listByCedula("1234567890").isEmpty());
        verify(appointmentEventService).record(any(), eq(AppointmentEventType.CANCELLED), eq("573043370408"));
    }

    @Test
    void shouldMarkConfirmedInAsistencia() {
        LocalDate date = nextWeekday(LocalDate.now(ZONE).plusDays(1));
        Appointment scheduled = appointmentService.schedule(
                "573043370408",
                "Julian",
                "1234567890",
                date,
                LocalTime.of(9, 0)
        );

        Appointment confirmed = appointmentService.markConfirmed(scheduled.id(), "573043370408");
        assertEquals(AttendanceStatus.CONFIRMO.name(), confirmed.asistencia());
        assertEquals(
                AttendanceStatus.CONFIRMO.name(),
                repository.findById(scheduled.id()).orElseThrow().asistencia()
        );
        verify(appointmentEventService).record(any(), eq(AppointmentEventType.CONFIRMED), eq("573043370408"));
    }

    @Test
    void shouldNotOfferColombianHolidays() {
        LocalDate today = LocalDate.now(ZONE);
        for (LocalDate date : appointmentService.listAvailableDates()) {
            assertFalse(ColombianHolidays.isHoliday(date), "Holiday offered: " + date);
        }
        LocalDate holiday = ColombianHolidays.forYear(today.getYear() + 1).iterator().next();
        assertTrue(appointmentService.listAvailableTimes(holiday).isEmpty());
        assertThrows(
                AppointmentException.class,
                () -> appointmentService.schedule(
                        "573043370408",
                        "Julian",
                        "1234567890",
                        holiday,
                        LocalTime.of(10, 0)
                )
        );
    }

    @Test
    void shouldRejectSameDayBooking() {
        LocalDate today = LocalDate.now(ZONE);
        assertThrows(
                AppointmentException.class,
                () -> appointmentService.schedule(
                        "573043370408",
                        "Julian",
                        "1234567890",
                        today,
                        LocalTime.of(10, 0)
                )
        );
    }

    @Test
    void shouldRejectSecondAppointmentSameDayForSameCedula() {
        LocalDate date = nextWeekday(LocalDate.now(ZONE).plusDays(1));

        appointmentService.schedule(
                "573043370408",
                "Julian",
                "1234567890",
                date,
                LocalTime.of(9, 0)
        );

        AppointmentException exception = assertThrows(
                AppointmentException.class,
                () -> appointmentService.schedule(
                        "573043370408",
                        "Julian",
                        "1234567890",
                        date,
                        LocalTime.of(11, 0)
                )
        );

        assertTrue(exception.getMessage().contains("Ya tienes una cita reservada para ese día"));
        assertEquals(1, appointmentService.listByCedula("1234567890").size());
    }

    @Test
    void shouldKeepOnlyOneAppointmentWhenSameCedulaBooksConcurrently() throws Exception {
        LocalDate date = nextWeekday(LocalDate.now(ZONE).plusDays(1));
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        ExecutorService executor = Executors.newFixedThreadPool(2);

        executor.submit(() -> scheduleConcurrently(start, successes, rejected, date, LocalTime.of(9, 0)));
        executor.submit(() -> scheduleConcurrently(start, successes, rejected, date, LocalTime.of(10, 0)));
        start.countDown();
        executor.shutdown();

        assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        assertEquals(1, successes.get());
        assertEquals(1, rejected.get());
        assertEquals(1, appointmentService.listByCedula("1234567890").size());
    }

    private void scheduleConcurrently(
            CountDownLatch start,
            AtomicInteger successes,
            AtomicInteger rejected,
            LocalDate date,
            LocalTime time
    ) {
        try {
            start.await();
            appointmentService.schedule(
                    "573043370408",
                    "Julian",
                    "1234567890",
                    date,
                    time
            );
            successes.incrementAndGet();
        } catch (AppointmentException exception) {
            rejected.incrementAndGet();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void saturdayDoesNotOfferNoonSlotsInConsultorioB() {
        LocalDate saturday = LocalDate.now(ZONE).plusDays(1);
        while (saturday.getDayOfWeek() != DayOfWeek.SATURDAY || ColombianHolidays.isHoliday(saturday)) {
            saturday = saturday.plusDays(1);
        }
        List<LocalTime> times = appointmentService.listAvailableTimes(saturday);
        assertFalse(times.contains(LocalTime.of(12, 0)));
        assertFalse(times.contains(LocalTime.of(12, 20)));
        assertFalse(times.contains(LocalTime.of(12, 40)));
        assertTrue(times.contains(LocalTime.of(8, 0)));
        assertTrue(times.contains(LocalTime.of(11, 40)));
        assertTrue(times.contains(LocalTime.of(13, 0)));
        assertTrue(times.contains(LocalTime.of(16, 40)));
        assertFalse(times.contains(LocalTime.of(17, 0)));
        assertFalse(times.contains(LocalTime.of(17, 40)));
    }

    private LocalDate nextWeekday(LocalDate start) {
        LocalDate date = start;
        while (date.getDayOfWeek() == DayOfWeek.SUNDAY || ColombianHolidays.isHoliday(date)) {
            date = date.plusDays(1);
        }
        return date;
    }
}
