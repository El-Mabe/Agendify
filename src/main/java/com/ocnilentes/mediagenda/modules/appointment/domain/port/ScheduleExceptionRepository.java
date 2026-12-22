package com.ocnilentes.mediagenda.modules.appointment.domain.port;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ScheduleExceptionRepository {

    /** Horarios especiales con fecha entre from y to, ambos incluidos. */
    List<ScheduleException> findBetween(LocalDate from, LocalDate to);

    List<ScheduleException> saveAll(List<ScheduleException> exceptions);

    Optional<ScheduleException> findById(String id);

    void deleteById(String id);
}
