package com.ocnilentes.mediagenda.modules.appointment.domain.model;

/**
 * Appointment as seen by the web panel: the core appointment plus panel-only data.
 */
public record PanelAppointment(Appointment appointment, String notes, AppointmentOrigin origin) {
}
