package com.ocnilentes.mediagenda.modules.appointment.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;

/**
 * Horario especial de un consultorio en una fecha: reemplaza el horario normal de {@link ClinicSchedule}
 * solo ese día. No abre domingos ni festivos, y los bloqueos se aplican encima.
 *
 * @param endTime exclusivo: la última cita empieza una franja antes.
 * @param lunchStart y lunchEnd van juntos; ambos null = sin almuerzo.
 * @param updatedBy id del usuario del panel que la guardó por última vez.
 */
public record ScheduleException(
        String id,
        LocalDate date,
        Consultorio consultorio,
        LocalTime startTime,
        LocalTime endTime,
        LocalTime lunchStart,
        LocalTime lunchEnd,
        String reason,
        Instant updatedAt,
        String updatedBy
) {

    public ScheduleException {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(consultorio, "consultorio");
        Objects.requireNonNull(startTime, "startTime");
        Objects.requireNonNull(endTime, "endTime");
        if (!startTime.isBefore(endTime)) {
            throw new IllegalArgumentException("startTime debe ser anterior a endTime");
        }
        if ((lunchStart == null) != (lunchEnd == null)) {
            throw new IllegalArgumentException("lunchStart y lunchEnd van juntos");
        }
        if (lunchStart != null && !(startTime.isBefore(lunchStart)
                && lunchStart.isBefore(lunchEnd)
                && lunchEnd.isBefore(endTime))) {
            throw new IllegalArgumentException("El almuerzo debe estar dentro del horario");
        }
    }

    public boolean appliesTo(Consultorio target, LocalDate day) {
        return consultorio == target && date.equals(day);
    }

    public List<LocalTime> slots() {
        if (lunchStart == null) {
            return List.copyOf(ClinicSchedule.generateSlots(startTime, endTime));
        }
        return ClinicSchedule.merge(
                ClinicSchedule.generateSlots(startTime, lunchStart),
                ClinicSchedule.generateSlots(lunchEnd, endTime)
        );
    }
}
