package com.ocnilentes.mediagenda.modules.appointment.domain.port;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleBlock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ScheduleBlockRepository {

    /** Bloqueos con fecha entre from y to, ambos incluidos. */
    List<ScheduleBlock> findBetween(LocalDate from, LocalDate to);

    List<ScheduleBlock> saveAll(List<ScheduleBlock> blocks);

    Optional<ScheduleBlock> findById(String id);

    void deleteById(String id);
}
