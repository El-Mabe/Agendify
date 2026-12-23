package com.ocnilentes.mediagenda.modules.appointment.outbound.persistence;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.AppointmentOrigin;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.PanelAppointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.PanelAppointmentRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;

@Repository
public class JpaPanelAppointmentRepository implements PanelAppointmentRepository {

    private static final AppointmentJpaEntity.Status ACTIVE = AppointmentJpaEntity.Status.SCHEDULED;

    private final SpringDataAppointmentRepository springData;

    public JpaPanelAppointmentRepository(SpringDataAppointmentRepository springData) {
        this.springData = springData;
    }

    @Override
    public List<PanelAppointment> findActiveBetween(LocalDate from, LocalDate to, Consultorio office) {
        List<AppointmentJpaEntity> entities = office == null
                ? springData.findByDateBetweenAndStatusOrderByDateAscTimeAscConsultorioAsc(from, to, ACTIVE)
                : springData.findByDateBetweenAndConsultorioAndStatusOrderByDateAscTimeAsc(from, to, office, ACTIVE);
        return entities.stream().map(JpaPanelAppointmentRepository::toPanel).toList();
    }

    @Override
    public List<PanelAppointment> findCancelledBetween(LocalDate from, LocalDate to) {
        return springData.findByDateBetweenAndStatusOrderByDateAscTimeAscConsultorioAsc(
                from,
                to,
                AppointmentJpaEntity.Status.CANCELLED
        ).stream().map(JpaPanelAppointmentRepository::toPanel).toList();
    }

    @Override
    public Optional<PanelAppointment> findActiveById(String id) {
        return springData.findByIdAndStatus(id, ACTIVE).map(JpaPanelAppointmentRepository::toPanel);
    }

    @Override
    public boolean existsActiveForCedulaOnDate(String cedula, LocalDate date, String excludedId) {
        return springData.existsByCedulaAndDateAndStatusAndIdNot(
                cedula,
                date,
                ACTIVE,
                excludedId == null ? "" : excludedId
        );
    }

    @Override
    public PanelAppointment createManual(Appointment appointment, String notes) {
        AppointmentJpaEntity entity = new AppointmentJpaEntity();
        entity.setId(appointment.id());
        entity.setDate(appointment.date());
        entity.setTime(appointment.time());
        entity.setConsultorio(appointment.consultorio());
        entity.setPatientName(appointment.patientName());
        entity.setCedula(appointment.cedula());
        entity.setPhone(appointment.phone());
        entity.setAsistencia(appointment.asistencia());
        entity.setAdditional(appointment.additional());
        entity.setNotes(notes);
        entity.setStatus(ACTIVE);
        entity.setOrigin(AppointmentJpaEntity.Origin.MANUAL);
        return toPanel(saveAndFlush(entity));
    }

    @Override
    public PanelAppointment updatePatientData(
            String id,
            String patientName,
            String cedula,
            String phone,
            String notes,
            String attendance
    ) {
        AppointmentJpaEntity entity = springData.findByIdAndStatus(id, ACTIVE)
                .orElseThrow(() -> ApiException.notFound("APPOINTMENT_NOT_FOUND", "Appointment not found."));
        entity.setPatientName(patientName);
        entity.setCedula(cedula);
        entity.setPhone(phone);
        entity.setNotes(notes);
        entity.setAsistencia(attendance);
        return toPanel(saveAndFlush(entity));
    }

    private AppointmentJpaEntity saveAndFlush(AppointmentJpaEntity entity) {
        try {
            return springData.saveAndFlush(entity);
        } catch (DataIntegrityViolationException exception) {
            String message = exception.getMostSpecificCause().getMessage();
            if (message != null && message.contains("uq_appointments_active_slot")) {
                throw ApiException.conflict("SLOT_TAKEN", "That time slot is already taken.");
            }
            if (message != null && message.contains("uq_appointments_active_cedula_date")) {
                throw ApiException.unprocessable(
                        "DUPLICATE_PATIENT_DAY",
                        "This patient already has an appointment on that day."
                );
            }
            throw exception;
        }
    }

    private static PanelAppointment toPanel(AppointmentJpaEntity entity) {
        Appointment appointment = new Appointment(
                entity.getId(),
                entity.getDate(),
                entity.getTime(),
                entity.getConsultorio(),
                entity.getPatientName(),
                entity.getCedula(),
                entity.getPhone(),
                entity.getAsistencia(),
                entity.getSheetRowNumber(),
                entity.isAdditional()
        );
        return new PanelAppointment(appointment, entity.getNotes(), toOrigin(entity.getOrigin()));
    }

    private static AppointmentOrigin toOrigin(AppointmentJpaEntity.Origin origin) {
        if (origin == null) {
            return AppointmentOrigin.BOT;
        }
        return switch (origin) {
            case BOT -> AppointmentOrigin.BOT;
            // IMPORT es la carga inicial desde la hoja; para el panel es lo mismo que SHEET.
            case SHEET, IMPORT -> AppointmentOrigin.SHEET;
            case MANUAL -> AppointmentOrigin.MANUAL;
        };
    }
}
