package com.ocnilentes.mediagenda.modules.appointment.outbound.persistence;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDataScheduleBlockRepository extends JpaRepository<ScheduleBlockJpaEntity, String> {

    List<ScheduleBlockJpaEntity> findByDateBetweenOrderByDateAscStartTimeAsc(LocalDate from, LocalDate to);
}
