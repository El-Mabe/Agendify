package com.ocnilentes.mediagenda.modules.appointment.domain.port;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.PanelAppointment;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PanelAppointmentRepository {

    /**
     * Active appointments between both dates (inclusive). A null office means every office.
     */
    List<PanelAppointment> findActiveBetween(LocalDate from, LocalDate to, Consultorio office);

    /** Cancelled appointments between both dates (inclusive), every office. */
    List<PanelAppointment> findCancelledBetween(LocalDate from, LocalDate to);

    Optional<PanelAppointment> findActiveById(String id);

    boolean existsActiveForCedulaOnDate(String cedula, LocalDate date, String excludedId);

    PanelAppointment createManual(Appointment appointment, String notes);

    PanelAppointment updatePatientData(
            String id,
            String patientName,
            String cedula,
            String phone,
            String notes,
            String attendance
    );
}
