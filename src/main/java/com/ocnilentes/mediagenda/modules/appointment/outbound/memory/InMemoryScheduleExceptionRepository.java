package com.ocnilentes.mediagenda.modules.appointment.outbound.memory;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleException;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.ScheduleExceptionRepository;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryScheduleExceptionRepository implements ScheduleExceptionRepository {

    private final Map<String, ScheduleException> exceptions = new ConcurrentHashMap<>();

    @Override
    public List<ScheduleException> findBetween(LocalDate from, LocalDate to) {
        return exceptions.values().stream()
                .filter(exception -> !exception.date().isBefore(from) && !exception.date().isAfter(to))
                .sorted(Comparator.comparing(ScheduleException::date).thenComparing(ScheduleException::consultorio))
                .toList();
    }

    @Override
    public List<ScheduleException> saveAll(List<ScheduleException> toSave) {
        toSave.forEach(exception -> exceptions.put(exception.id(), exception));
        return List.copyOf(toSave);
    }

    @Override
    public Optional<ScheduleException> findById(String id) {
        return Optional.ofNullable(exceptions.get(id));
    }

    @Override
    public void deleteById(String id) {
        exceptions.remove(id);
    }
}
