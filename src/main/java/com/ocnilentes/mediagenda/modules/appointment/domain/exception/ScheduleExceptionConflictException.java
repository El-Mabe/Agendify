package com.ocnilentes.mediagenda.modules.appointment.domain.exception;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import java.util.List;

/** Con el horario pedido quedarían citas por fuera; recepción debe moverlas o cancelarlas primero. */
public class ScheduleExceptionConflictException extends RuntimeException {

    private final List<Appointment> conflicts;

    public ScheduleExceptionConflictException(List<Appointment> conflicts) {
        super("Hay " + conflicts.size() + " cita(s) agendada(s) fuera de ese horario.");
        this.conflicts = List.copyOf(conflicts);
    }

    public List<Appointment> conflicts() {
        return conflicts;
    }
}
