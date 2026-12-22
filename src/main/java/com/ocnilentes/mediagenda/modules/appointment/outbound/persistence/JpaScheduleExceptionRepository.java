package com.ocnilentes.mediagenda.modules.appointment.outbound.persistence;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleException;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.ScheduleExceptionRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class JpaScheduleExceptionRepository implements ScheduleExceptionRepository {

    private final SpringDataScheduleExceptionRepository springData;

    public JpaScheduleExceptionRepository(SpringDataScheduleExceptionRepository springData) {
        this.springData = springData;
    }

    @Override
    public List<ScheduleException> findBetween(LocalDate from, LocalDate to) {
        return springData.findByDateBetweenOrderByDateAscConsultorioAsc(from, to).stream()
                .map(ScheduleExceptionJpaEntity::toDomain)
                .toList();
    }

    @Override
    public List<ScheduleException> saveAll(List<ScheduleException> exceptions) {
        return springData.saveAll(exceptions.stream().map(ScheduleExceptionJpaEntity::from).toList()).stream()
                .map(ScheduleExceptionJpaEntity::toDomain)
                .toList();
    }

    @Override
    public Optional<ScheduleException> findById(String id) {
        return springData.findById(id).map(ScheduleExceptionJpaEntity::toDomain);
    }

    @Override
    public void deleteById(String id) {
        springData.deleteById(id);
    }
}
