package com.ocnilentes.mediagenda.modules.appointment.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Objects;

/**
 * Bloqueo de agenda: un día completo o un rango de horas [startTime, endTime),
 * para un consultorio o para ambos (consultorio == null).
 *
 * @param createdBy id del usuario del panel que lo creó; null en bloqueos anteriores al panel.
 */
public record ScheduleBlock(
        String id,
        LocalDate date,
        LocalTime startTime,
        LocalTime endTime,
        Consultorio consultorio,
        String reason,
        Instant createdAt,
        String createdBy
) {

    public ScheduleBlock(
            String id,
            LocalDate date,
            LocalTime startTime,
            LocalTime endTime,
            Consultorio consultorio,
            String reason,
            Instant createdAt
    ) {
        this(id, date, startTime, endTime, consultorio, reason, createdAt, null);
    }

    public ScheduleBlock {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(date, "date");
        if ((startTime == null) != (endTime == null)) {
            throw new IllegalArgumentException("startTime y endTime van juntos");
        }
        if (startTime != null && !startTime.isBefore(endTime)) {
            throw new IllegalArgumentException("startTime debe ser anterior a endTime");
        }
    }

    public boolean isFullDay() {
        return startTime == null;
    }

    public boolean appliesTo(Consultorio target) {
        return consultorio == null || consultorio == target;
    }

    public boolean blocks(Consultorio target, LocalDate day, LocalTime time) {
        if (!date.equals(day) || !appliesTo(target)) {
            return false;
        }
        return isFullDay() || (!time.isBefore(startTime) && time.isBefore(endTime));
    }
}
