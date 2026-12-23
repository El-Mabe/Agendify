package com.ocnilentes.mediagenda.modules.appointment.application;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.AppointmentEventType;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.AttendanceStatus;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ClinicSchedule;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.PanelAppointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.AppointmentRepository;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.PanelAppointmentRepository;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.ScheduleBlockRepository;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.ScheduleExceptionRepository;
import com.ocnilentes.mediagenda.modules.patient.application.CedulaValidator;
import com.ocnilentes.mediagenda.modules.patient.application.PatientNameValidator;
import com.ocnilentes.mediagenda.modules.patient.application.PatientService;
import com.ocnilentes.mediagenda.modules.patient.domain.exception.PatientException;
import com.ocnilentes.mediagenda.modules.whatsapp.application.WhatsappPhoneNormalizer;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Appointment use cases for the web panel. Unlike the WhatsApp bot, the panel can book for today.
 */
@Service
public class PanelAppointmentService {

    static final int MAX_RANGE_DAYS = 31;
    static final int MAX_NOTES_LENGTH = 500;
    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/Bogota");

    /** Los adicionales empiezan entre las 06:00 y las 20:40 (terminan a más tardar a las 21:00). */
    private static final LocalTime ADDITIONAL_FROM = LocalTime.of(6, 0);
    private static final LocalTime ADDITIONAL_UNTIL = LocalTime.of(21, 0);

    private final PanelAppointmentRepository panelRepository;
    private final AppointmentRepository appointmentRepository;
    private final AppointmentEventService eventService;
    private final AppointmentSheetSyncService sheetSyncService;
    private final ScheduleBlockRepository scheduleBlockRepository;
    private final ScheduleExceptionRepository scheduleExceptionRepository;
    private final PatientService patientService;
    private final Clock clock;

    @Autowired
    public PanelAppointmentService(
            PanelAppointmentRepository panelRepository,
            AppointmentRepository appointmentRepository,
            AppointmentEventService eventService,
            AppointmentSheetSyncService sheetSyncService,
            ScheduleBlockRepository scheduleBlockRepository,
            ScheduleExceptionRepository scheduleExceptionRepository,
            PatientService patientService
    ) {
        this(
                panelRepository,
                appointmentRepository,
                eventService,
                sheetSyncService,
                scheduleBlockRepository,
                scheduleExceptionRepository,
                patientService,
                Clock.system(CLINIC_ZONE)
        );
    }

    PanelAppointmentService(
            PanelAppointmentRepository panelRepository,
            AppointmentRepository appointmentRepository,
            AppointmentEventService eventService,
            AppointmentSheetSyncService sheetSyncService,
            ScheduleBlockRepository scheduleBlockRepository,
            ScheduleExceptionRepository scheduleExceptionRepository,
            PatientService patientService,
            Clock clock
    ) {
        this.panelRepository = panelRepository;
        this.appointmentRepository = appointmentRepository;
        this.eventService = eventService;
        this.sheetSyncService = sheetSyncService;
        this.scheduleBlockRepository = scheduleBlockRepository;
        this.scheduleExceptionRepository = scheduleExceptionRepository;
        this.patientService = patientService;
        this.clock = clock;
    }

    public List<PanelAppointment> list(LocalDate from, LocalDate to, Consultorio office) {
        if (from == null) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "The 'from' date is required.");
        }
        LocalDate end = to == null ? from : to;
        if (end.isBefore(from)) {
            throw ApiException.unprocessable("INVALID_RANGE", "The 'to' date must not be before 'from'.");
        }
        if (ChronoUnit.DAYS.between(from, end) >= MAX_RANGE_DAYS) {
            throw ApiException.unprocessable(
                    "RANGE_TOO_LARGE",
                    "The date range cannot exceed " + MAX_RANGE_DAYS + " days."
            );
        }
        return panelRepository.findActiveBetween(from, end, office);
    }

    @Transactional
    public PanelAppointment create(CreateCommand command) {
        if (command.date() == null || command.time() == null || command.office() == null) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "Date, time and office are required.");
        }
        PatientData data = validatePatientData(
                command.patientName(),
                command.cedula(),
                command.phone(),
                command.notes(),
                command.attendance()
        );
        if (command.date().isBefore(LocalDate.now(clock))) {
            throw ApiException.unprocessable("PAST_DATE", "Appointments cannot be created in the past.");
        }
        if (command.additional()) {
            validateAdditional(command.date(), command.time(), command.office());
        } else if (!isBookableSlot(command.date(), command.time(), command.office())) {
            throw ApiException.unprocessable(
                    "SLOT_UNAVAILABLE",
                    "That time slot is not available (lunch, Sunday, holiday, blocked or outside hours)."
            );
        }
        if (appointmentRepository.existsSlot(command.date(), command.time(), command.office())) {
            throw ApiException.conflict("SLOT_TAKEN", "That time slot is already taken.");
        }
        ensureNoOtherAppointmentThatDay(data.cedula(), command.date(), null);

        Appointment appointment = new Appointment(
                UUID.randomUUID().toString(),
                command.date(),
                command.time(),
                command.office(),
                data.patientName(),
                data.cedula(),
                data.phone(),
                data.attendance(),
                null,
                command.additional()
        );
        PanelAppointment created = panelRepository.createManual(appointment, data.notes());
        patientService.registerIfAbsent(data.cedula(), data.patientName(), data.phone());
        eventService.record(created.appointment(), AppointmentEventType.SCHEDULED, null);
        sheetSyncService.syncCreated(created.appointment());
        return created;
    }

    @Transactional
    public PanelAppointment update(String id, UpdateCommand command) {
        PanelAppointment current = findOrThrow(id);
        PatientData data = validatePatientData(
                command.patientName(),
                command.cedula(),
                command.phone(),
                command.notes(),
                command.attendance()
        );
        ensureNoOtherAppointmentThatDay(data.cedula(), current.appointment().date(), id);

        PanelAppointment updated = panelRepository.updatePatientData(
                id,
                data.patientName(),
                data.cedula(),
                data.phone(),
                data.notes(),
                data.attendance()
        );
        patientService.registerIfAbsent(data.cedula(), data.patientName(), data.phone());
        // UPSERT reescribe la fila completa en la hoja, incluida la asistencia.
        sheetSyncService.syncCreated(updated.appointment());
        return updated;
    }

    @Transactional
    public void cancel(String id) {
        Appointment appointment = findOrThrow(id).appointment();
        eventService.record(appointment, AppointmentEventType.CANCELLED, null);
        appointmentRepository.delete(appointment);
        sheetSyncService.syncCancelled(appointment);
    }

    private PanelAppointment findOrThrow(String id) {
        if (!StringUtils.hasText(id)) {
            throw ApiException.notFound("APPOINTMENT_NOT_FOUND", "Appointment not found.");
        }
        return panelRepository.findActiveById(id.trim())
                .orElseThrow(() -> ApiException.notFound("APPOINTMENT_NOT_FOUND", "Appointment not found."));
    }

    private boolean isBookableSlot(LocalDate date, LocalTime time, Consultorio office) {
        return isWorkingSlot(date, time, office) && isOpen(date, time, office);
    }

    /** Un adicional va por fuera del horario del día (antes, después o en el almuerzo), nunca en domingo o festivo. */
    private void validateAdditional(LocalDate date, LocalTime time, Consultorio office) {
        if (!ClinicSchedule.isSlotAligned(time)
                || time.isBefore(ADDITIONAL_FROM)
                || !time.isBefore(ADDITIONAL_UNTIL)) {
            throw ApiException.unprocessable(
                    "INVALID_ADDITIONAL_TIME",
                    "Additional appointments go from 06:00 to 20:40, on the hour, :20 or :40."
            );
        }
        if (!isOpen(date, time, office)) {
            throw ApiException.unprocessable(
                    "SLOT_UNAVAILABLE", "That time slot is not available (Sunday, holiday or blocked).");
        }
        if (isWorkingSlot(date, time, office)) {
            throw ApiException.unprocessable(
                    "NOT_ADDITIONAL", "That time is inside the office hours; book it as a regular appointment.");
        }
    }

    private boolean isWorkingSlot(LocalDate date, LocalTime time, Consultorio office) {
        return ClinicSchedule.slotsFor(office, date, scheduleExceptionRepository.findBetween(date, date))
                .contains(time);
    }

    /** Ni domingo, ni festivo, ni bloqueado. */
    private boolean isOpen(LocalDate date, LocalTime time, Consultorio office) {
        if (date.getDayOfWeek() == DayOfWeek.SUNDAY || appointmentRepository.findHolidays().contains(date)) {
            return false;
        }
        return scheduleBlockRepository.findBetween(date, date).stream()
                .noneMatch(block -> block.blocks(office, date, time));
    }

    private void ensureNoOtherAppointmentThatDay(String cedula, LocalDate date, String excludedId) {
        if (panelRepository.existsActiveForCedulaOnDate(cedula, date, excludedId)) {
            throw ApiException.unprocessable(
                    "DUPLICATE_PATIENT_DAY",
                    "This patient already has an appointment on that day."
            );
        }
    }

    private PatientData validatePatientData(
            String patientName,
            String cedula,
            String phone,
            String notes,
            String attendance
    ) {
        String validName;
        try {
            validName = PatientNameValidator.normalizeAndValidate(patientName);
        } catch (PatientException exception) {
            throw ApiException.unprocessable(
                    "INVALID_PATIENT_NAME",
                    "Patient name is required and may contain only letters and spaces (max 40 characters)."
            );
        }
        String validCedula;
        try {
            validCedula = CedulaValidator.normalizeAndValidate(cedula);
        } catch (PatientException exception) {
            throw ApiException.unprocessable(
                    "INVALID_DOCUMENT_NUMBER",
                    "Document number must contain 6 to 10 digits."
            );
        }
        if (!WhatsappPhoneNormalizer.isLikelyPhone(phone)) {
            throw ApiException.unprocessable("INVALID_PHONE", "Phone number is not valid.");
        }
        String validNotes = StringUtils.hasText(notes) ? notes.trim() : null;
        if (validNotes != null && validNotes.length() > MAX_NOTES_LENGTH) {
            throw ApiException.unprocessable(
                    "NOTES_TOO_LONG",
                    "Notes cannot exceed " + MAX_NOTES_LENGTH + " characters."
            );
        }
        return new PatientData(
                validName,
                validCedula,
                WhatsappPhoneNormalizer.normalize(phone),
                validNotes,
                toStoredAttendance(attendance)
        );
    }

    private String toStoredAttendance(String attendance) {
        if (!StringUtils.hasText(attendance)) {
            return null;
        }
        // Se guarda como en el desplegable de la hoja ("NO ASISTIO"), porque la sincronización lo copia tal cual.
        return AttendanceStatus.parse(attendance)
                .map(AttendanceStatus::sheetValue)
                .orElseThrow(() -> ApiException.unprocessable(
                        "INVALID_ATTENDANCE",
                        "Attendance must be one of CONFIRMO, LLEGO, ASISTIO, NO_ASISTIO or CANCELO."
                ));
    }

    public record CreateCommand(
            LocalDate date,
            LocalTime time,
            Consultorio office,
            String patientName,
            String cedula,
            String phone,
            String notes,
            String attendance,
            boolean additional
    ) {
    }

    public record UpdateCommand(
            String patientName,
            String cedula,
            String phone,
            String notes,
            String attendance
    ) {
    }

    private record PatientData(
            String patientName,
            String cedula,
            String phone,
            String notes,
            String attendance
    ) {
    }
}
