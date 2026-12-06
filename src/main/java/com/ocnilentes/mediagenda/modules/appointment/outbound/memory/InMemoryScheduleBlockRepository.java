package com.ocnilentes.mediagenda.modules.appointment.outbound.memory;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleBlock;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.ScheduleBlockRepository;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryScheduleBlockRepository implements ScheduleBlockRepository {

    private final Map<String, ScheduleBlock> blocks = new ConcurrentHashMap<>();

    @Override
    public List<ScheduleBlock> findBetween(LocalDate from, LocalDate to) {
        return blocks.values().stream()
                .filter(block -> !block.date().isBefore(from) && !block.date().isAfter(to))
                .sorted(Comparator.comparing(ScheduleBlock::date)
                        .thenComparing(block -> block.startTime() == null ? LocalTime.MIN : block.startTime()))
                .toList();
    }

    @Override
    public List<ScheduleBlock> saveAll(List<ScheduleBlock> toSave) {
        toSave.forEach(block -> blocks.put(block.id(), block));
        return List.copyOf(toSave);
    }

    @Override
    public Optional<ScheduleBlock> findById(String id) {
        return Optional.ofNullable(blocks.get(id));
    }

    @Override
    public void deleteById(String id) {
        blocks.remove(id);
    }
}
