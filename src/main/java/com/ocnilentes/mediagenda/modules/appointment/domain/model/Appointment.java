package com.ocnilentes.mediagenda.modules.appointment.domain.model;

import java.time.LocalDate;
import java.time.LocalTime;

/** @param additional cita «adicional»: por fuera del horario a propósito; solo la crea el panel. */
public record Appointment(
        String id,
        LocalDate date,
        LocalTime time,
        Consultorio consultorio,
        String patientName,
        String cedula,
        String phone,
        String asistencia,
        Integer sheetRowNumber,
        boolean additional
) {
    /** Cita dentro del horario. */
    public Appointment(
            String id,
            LocalDate date,
            LocalTime time,
            Consultorio consultorio,
            String patientName,
            String cedula,
            String phone,
            String asistencia,
            Integer sheetRowNumber
    ) {
        this(id, date, time, consultorio, patientName, cedula, phone, asistencia, sheetRowNumber, false);
    }

    public Appointment withAsistencia(String value) {
        return new Appointment(
                id, date, time, consultorio, patientName, cedula, phone, value, sheetRowNumber, additional
        );
    }
}
