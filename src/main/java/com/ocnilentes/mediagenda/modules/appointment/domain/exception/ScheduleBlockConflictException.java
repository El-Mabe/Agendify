package com.ocnilentes.mediagenda.modules.appointment.domain.exception;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import java.util.List;

/** El bloqueo pedido cubre citas ya agendadas; recepción debe moverlas o cancelarlas primero. */
public class ScheduleBlockConflictException extends RuntimeException {

    private final List<Appointment> conflicts;

    public ScheduleBlockConflictException(List<Appointment> conflicts) {
        super("Hay " + conflicts.size() + " cita(s) agendada(s) en el horario que quieres bloquear. "
                + "Muévelas o cancélalas antes de bloquear.");
        this.conflicts = List.copyOf(conflicts);
    }

    public List<Appointment> conflicts() {
        return conflicts;
    }
}
