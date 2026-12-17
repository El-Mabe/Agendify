package com.ocnilentes.mediagenda.modules.order.outbound.persistence;

import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrder;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrderStatus;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderDateType;
import com.ocnilentes.mediagenda.modules.order.domain.port.LabOrderRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

@Repository
public class JpaLabOrderRepository implements LabOrderRepository {

    private final SpringDataLabOrderRepository springData;

    public JpaLabOrderRepository(SpringDataLabOrderRepository springData) {
        this.springData = springData;
    }

    @Override
    public List<LabOrder> search(
            OrderDateType dateType,
            LocalDate from,
            LocalDate to,
            String normalizedQuery,
            LabOrderStatus status
    ) {
        String query = anyText(normalizedQuery);
        List<LabOrderStatus> statuses = anyStatus(status);
        List<LabOrderJpaEntity> entities = dateType == OrderDateType.SALE
                ? springData.searchBySaleDate(from, to, query, statuses)
                : springData.searchByArrivalDate(from, to, query, statuses);
        return entities.stream().map(LabOrderJpaEntity::toDomain).toList();
    }

    @Override
    public List<LabOrder> searchAllDates(String normalizedQuery, LabOrderStatus status, boolean oldestFirst, int limit) {
        String query = anyText(normalizedQuery);
        List<LabOrderStatus> statuses = anyStatus(status);
        PageRequest page = PageRequest.of(0, limit);
        List<LabOrderJpaEntity> entities = oldestFirst
                ? springData.searchAllOldestFirst(query, statuses, page)
                : springData.searchAllNewestFirst(query, statuses, page);
        return entities.stream().map(LabOrderJpaEntity::toDomain).toList();
    }

    @Override
    public long countByStatus(LabOrderStatus status) {
        return springData.countByStatus(status);
    }

    @Override
    public long countReadyArrivedOnOrBefore(LocalDate date) {
        return springData.countByStatusAndArrivalDateLessThanEqual(LabOrderStatus.READY, date);
    }

    @Override
    public Optional<LocalDate> oldestReadyArrival() {
        return Optional.ofNullable(springData.findOldestArrivalDate(LabOrderStatus.READY));
    }

    @Override
    public Optional<LabOrder> findById(String id) {
        return springData.findById(id).map(LabOrderJpaEntity::toDomain);
    }

    @Override
    public Optional<LabOrder> findByOrderNumber(String orderNumber) {
        return springData.findByOrderNumber(orderNumber).map(LabOrderJpaEntity::toDomain);
    }

    @Override
    public Set<String> findExistingOrderNumbers(Collection<String> orderNumbers) {
        if (orderNumbers.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(springData.findExistingOrderNumbers(orderNumbers));
    }

    @Override
    public List<LabOrder> insertAll(List<LabOrder> orders) {
        List<LabOrderJpaEntity> entities = orders.stream().map(LabOrderJpaEntity::create).toList();
        try {
            return springData.saveAllAndFlush(entities).stream().map(LabOrderJpaEntity::toDomain).toList();
        } catch (DataIntegrityViolationException exception) {
            // Otra petición registró el mismo número entre la validación y el guardado.
            throw ApiException.conflict("DUPLICATE_ORDER_NUMBER", "An order number in the batch already exists.");
        }
    }

    @Override
    public LabOrder update(LabOrder order) {
        LabOrderJpaEntity entity = springData.findById(order.id())
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found."));
        entity.applyMutableFields(order);
        return springData.saveAndFlush(entity).toDomain();
    }

    @Override
    public List<LabOrder> findReadyArrivedSince(LocalDate from) {
        return springData.findByStatusAndArrivalDateGreaterThanEqualOrderByArrivalDateAsc(LabOrderStatus.READY, from)
                .stream()
                .map(LabOrderJpaEntity::toDomain)
                .toList();
    }

    @Override
    public List<LabOrder> findDeliveredBetween(Instant from, Instant to) {
        return springData
                .findByStatusAndDeliveredAtGreaterThanEqualAndDeliveredAtLessThanOrderByDeliveredAtAsc(
                        LabOrderStatus.DELIVERED, from, to)
                .stream()
                .map(LabOrderJpaEntity::toDomain)
                .toList();
    }

    private static String anyText(String normalizedQuery) {
        return normalizedQuery == null ? "" : normalizedQuery;
    }

    private static List<LabOrderStatus> anyStatus(LabOrderStatus status) {
        return status == null ? List.of(LabOrderStatus.values()) : List.of(status);
    }
}
