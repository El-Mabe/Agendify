package com.ocnilentes.mediagenda.modules.appointment.outbound.persistence;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDataScheduleExceptionRepository extends JpaRepository<ScheduleExceptionJpaEntity, String> {

    List<ScheduleExceptionJpaEntity> findByDateBetweenOrderByDateAscConsultorioAsc(LocalDate from, LocalDate to);
}
