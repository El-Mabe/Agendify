package com.ocnilentes.mediagenda.modules.appointment.outbound.persistence;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleBlock;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.ScheduleBlockRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class JpaScheduleBlockRepository implements ScheduleBlockRepository {

    private final SpringDataScheduleBlockRepository springData;

    public JpaScheduleBlockRepository(SpringDataScheduleBlockRepository springData) {
        this.springData = springData;
    }

    @Override
    public List<ScheduleBlock> findBetween(LocalDate from, LocalDate to) {
        return springData.findByDateBetweenOrderByDateAscStartTimeAsc(from, to).stream()
                .map(ScheduleBlockJpaEntity::toDomain)
                .toList();
    }

    @Override
    public List<ScheduleBlock> saveAll(List<ScheduleBlock> blocks) {
        return springData.saveAll(blocks.stream().map(ScheduleBlockJpaEntity::from).toList()).stream()
                .map(ScheduleBlockJpaEntity::toDomain)
                .toList();
    }

    @Override
    public Optional<ScheduleBlock> findById(String id) {
        return springData.findById(id).map(ScheduleBlockJpaEntity::toDomain);
    }

    @Override
    public void deleteById(String id) {
        springData.deleteById(id);
    }
}
