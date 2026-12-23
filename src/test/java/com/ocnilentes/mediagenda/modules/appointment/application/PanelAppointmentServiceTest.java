package com.ocnilentes.mediagenda.modules.appointment.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.AppointmentOrigin;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.PanelAppointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleBlock;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleException;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.AppointmentRepository;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.PanelAppointmentRepository;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.ScheduleBlockRepository;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.ScheduleExceptionRepository;
import com.ocnilentes.mediagenda.modules.patient.application.PatientService;
import com.ocnilentes.mediagenda.modules.patient.domain.model.Patient;
import com.ocnilentes.mediagenda.modules.patient.domain.port.PatientRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

class PanelAppointmentServiceTest {

    // Miércoles 2 de diciembre de 2026, 10:00 en Bogotá.
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-12-02T15:00:00Z"),
            ZoneId.of("America/Bogota")
    );

    private final PanelAppointmentRepository panelRepository = mock(PanelAppointmentRepository.class);
    private final AppointmentRepository appointmentRepository = mock(AppointmentRepository.class);
    private final AppointmentEventService eventService = mock(AppointmentEventService.class);
    private final AppointmentSheetSyncService sheetSyncService = mock(AppointmentSheetSyncService.class);
    private final ScheduleBlockRepository scheduleBlockRepository = mock(ScheduleBlockRepository.class);
    private final ScheduleExceptionRepository scheduleExceptionRepository = mock(ScheduleExceptionRepository.class);
    private final PatientRepository patientRepository = mock(PatientRepository.class);
    private PanelAppointmentService service;

    @BeforeEach
    void setUp() {
        service = new PanelAppointmentService(
                panelRepository,
                appointmentRepository,
                eventService,
                sheetSyncService,
                scheduleBlockRepository,
                scheduleExceptionRepository,
                new PatientService(patientRepository, 11),
                CLOCK
        );
        when(appointmentRepository.findHolidays()).thenReturn(Set.of());
        when(panelRepository.createManual(any(), any())).thenAnswer(invocation ->
                new PanelAppointment(invocation.getArgument(0), invocation.getArgument(1), AppointmentOrigin.MANUAL));
    }

    @Test
    void allowsBookingForToday() {
        PanelAppointment created = service.create(command(TODAY, LocalTime.of(8, 20), "NO ASISTIO"));

        assertEquals(TODAY, created.appointment().date());
        assertEquals("573001112233", created.appointment().phone());
        assertEquals("NO ASISTIO", created.appointment().asistencia());
        verify(sheetSyncService).syncCreated(created.appointment());
    }

    @Test
    void rejectsPastDates() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.create(command(TODAY.minusDays(1), LocalTime.of(8, 20), null))
        );

        assertEquals("PAST_DATE", exception.getCode());
        verify(panelRepository, never()).createManual(any(), any());
        verify(patientRepository, never()).insertIfAbsent(any());
    }

    @Test
    void createRegistersThePatientWithoutOverwritingAnExistingOne() {
        service.create(command(TODAY, LocalTime.of(8, 20), null));

        verify(patientRepository).insertIfAbsent(Patient.basic("1000000001", "Ana Perez", "573001112233"));
        verify(patientRepository, never()).save(any());
    }

    @Test
    void rejectsLunchSundayAndHolidays() {
        assertEquals("SLOT_UNAVAILABLE", assertThrows(ApiException.class,
                () -> service.create(command(TODAY, LocalTime.of(12, 0), null))).getCode());
        assertEquals("SLOT_UNAVAILABLE", assertThrows(ApiException.class,
                () -> service.create(command(LocalDate.of(2026, 12, 6), LocalTime.of(8, 0), null))).getCode());

        when(appointmentRepository.findHolidays()).thenReturn(Set.of(TODAY.plusDays(6)));
        assertEquals("SLOT_UNAVAILABLE", assertThrows(ApiException.class,
                () -> service.create(command(TODAY.plusDays(6), LocalTime.of(8, 0), null))).getCode());
    }

    @Test
    void rejectsBlockedSlots() {
        LocalDate day = TODAY.plusDays(1);
        when(scheduleBlockRepository.findBetween(day, day)).thenReturn(List.of(new ScheduleBlock(
                "b-1", day, LocalTime.of(8, 0), LocalTime.of(9, 0), Consultorio.A, "Training", Instant.now()
        )));

        assertEquals("SLOT_UNAVAILABLE", assertThrows(ApiException.class,
                () -> service.create(command(day, LocalTime.of(8, 20), null))).getCode());
        verify(panelRepository, never()).createManual(any(), any());

        // Outside the blocked range the slot is still bookable.
        PanelAppointment created = service.create(command(day, LocalTime.of(9, 0), null));
        assertEquals(LocalTime.of(9, 0), created.appointment().time());
    }

    @Test
    void booksInsideTheSpecialHoursAndRejectsTheRegularOnesLeftOut() {
        LocalDate day = TODAY.plusDays(1);
        when(scheduleExceptionRepository.findBetween(day, day)).thenReturn(List.of(new ScheduleException(
                "ex-1", day, Consultorio.A, LocalTime.of(7, 0), LocalTime.of(15, 0),
                LocalTime.of(12, 0), LocalTime.of(13, 0), null, Instant.now(), null
        )));

        assertEquals(LocalTime.of(7, 0),
                service.create(command(day, LocalTime.of(7, 0), null)).appointment().time());
        assertEquals("SLOT_UNAVAILABLE", assertThrows(ApiException.class,
                () -> service.create(command(day, LocalTime.of(15, 0), null))).getCode());
    }

    @Test
    void additionalGoesOnlyOutsideTheHoursOfTheDay() {
        for (LocalTime time : List.of(LocalTime.of(6, 0), LocalTime.of(12, 20), LocalTime.of(20, 40))) {
            assertTrue(service.create(additional(TODAY, time)).appointment().additional());
        }
        assertAdditionalRejected("NOT_ADDITIONAL", TODAY, LocalTime.of(8, 20));
        assertAdditionalRejected("INVALID_ADDITIONAL_TIME", TODAY, LocalTime.of(5, 40));
        assertAdditionalRejected("INVALID_ADDITIONAL_TIME", TODAY, LocalTime.of(21, 0));
        assertAdditionalRejected("INVALID_ADDITIONAL_TIME", TODAY, LocalTime.of(12, 10));

        // Con un horario especial, lo que queda por fuera es distinto.
        LocalDate day = TODAY.plusDays(1);
        when(scheduleExceptionRepository.findBetween(day, day)).thenReturn(List.of(new ScheduleException(
                "ex-1", day, Consultorio.A, LocalTime.of(7, 0), LocalTime.of(15, 0), null, null, null,
                Instant.now(), null
        )));
        assertAdditionalRejected("NOT_ADDITIONAL", day, LocalTime.of(12, 20));
        assertTrue(service.create(additional(day, LocalTime.of(15, 0))).appointment().additional());
    }

    @Test
    void additionalRespectsSundaysHolidaysBlocksAndTakenSlots() {
        assertAdditionalRejected("SLOT_UNAVAILABLE", LocalDate.of(2026, 12, 6), LocalTime.of(7, 0));
        LocalDate day = TODAY.plusDays(1);
        when(scheduleBlockRepository.findBetween(day, day)).thenReturn(List.of(new ScheduleBlock(
                "b-1", day, null, null, Consultorio.A, "Vacaciones", Instant.now()
        )));
        assertAdditionalRejected("SLOT_UNAVAILABLE", day, LocalTime.of(18, 0));
        when(appointmentRepository.findHolidays()).thenReturn(Set.of(TODAY.plusDays(6)));
        assertAdditionalRejected("SLOT_UNAVAILABLE", TODAY.plusDays(6), LocalTime.of(18, 0));
        when(appointmentRepository.existsSlot(TODAY, LocalTime.of(18, 0), Consultorio.A)).thenReturn(true);
        assertAdditionalRejected("SLOT_TAKEN", TODAY, LocalTime.of(18, 0));
        verify(panelRepository, never()).createManual(any(), any());
    }

    @Test
    void rejectsTakenSlotWithConflict() {
        when(appointmentRepository.existsSlot(TODAY, LocalTime.of(8, 20), Consultorio.A)).thenReturn(true);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.create(command(TODAY, LocalTime.of(8, 20), null))
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        assertEquals("SLOT_TAKEN", exception.getCode());
    }

    @Test
    void rejectsSecondAppointmentSameDayForPatient() {
        when(panelRepository.existsActiveForCedulaOnDate("1000000001", TODAY, null)).thenReturn(true);

        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.create(command(TODAY, LocalTime.of(8, 20), null))
        );

        assertEquals("DUPLICATE_PATIENT_DAY", exception.getCode());
    }

    @Test
    void rejectsUnknownAttendance() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.create(command(TODAY, LocalTime.of(8, 20), "TARDE"))
        );

        assertEquals("INVALID_ATTENDANCE", exception.getCode());
    }

    @Test
    void updateKeepsSlotAndExcludesItselfFromDuplicateCheck() {
        Appointment existing = new Appointment(
                "c-1", TODAY, LocalTime.of(8, 20), Consultorio.A,
                "Ana Perez", "1000000001", "573001112233", null, null
        );
        when(panelRepository.findActiveById("c-1"))
                .thenReturn(Optional.of(new PanelAppointment(existing, null, AppointmentOrigin.BOT)));
        when(panelRepository.updatePatientData(eq("c-1"), anyString(), anyString(), anyString(), any(), any()))
                .thenReturn(new PanelAppointment(existing, "Control", AppointmentOrigin.BOT));

        service.update("c-1", new PanelAppointmentService.UpdateCommand(
                "Ana Perez", "1000000001", "3001112233", " Control ", "LLEGO"
        ));

        verify(panelRepository).existsActiveForCedulaOnDate("1000000001", TODAY, "c-1");
        ArgumentCaptor<String> notes = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> attendance = ArgumentCaptor.forClass(String.class);
        verify(panelRepository).updatePatientData(
                eq("c-1"), eq("Ana Perez"), eq("1000000001"), eq("573001112233"),
                notes.capture(), attendance.capture()
        );
        assertEquals("Control", notes.getValue());
        assertEquals("LLEGO", attendance.getValue());
        verify(patientRepository).insertIfAbsent(Patient.basic("1000000001", "Ana Perez", "573001112233"));
        verify(patientRepository, never()).save(any());
    }

    @Test
    void updateOfUnknownAppointmentIsNotFound() {
        when(panelRepository.findActiveById("missing")).thenReturn(Optional.empty());

        ApiException exception = assertThrows(ApiException.class, () -> service.update(
                "missing",
                new PanelAppointmentService.UpdateCommand("Ana", "1000000001", "3001112233", null, null)
        ));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
    }

    @Test
    void rejectsRangesLongerThanAMonth() {
        ApiException exception = assertThrows(
                ApiException.class,
                () -> service.list(TODAY, TODAY.plusDays(PanelAppointmentService.MAX_RANGE_DAYS), null)
        );

        assertEquals("RANGE_TOO_LARGE", exception.getCode());
    }

    private static PanelAppointmentService.CreateCommand command(LocalDate date, LocalTime time, String attendance) {
        return new PanelAppointmentService.CreateCommand(
                date, time, Consultorio.A, "Ana Perez", "1000000001", "300 111 2233", "", attendance, false
        );
    }

    private static PanelAppointmentService.CreateCommand additional(LocalDate date, LocalTime time) {
        return new PanelAppointmentService.CreateCommand(
                date, time, Consultorio.A, "Ana Perez", "1000000001", "300 111 2233", "", null, true
        );
    }

    private void assertAdditionalRejected(String code, LocalDate date, LocalTime time) {
        assertEquals(code, assertThrows(ApiException.class, () -> service.create(additional(date, time))).getCode());
    }
}
