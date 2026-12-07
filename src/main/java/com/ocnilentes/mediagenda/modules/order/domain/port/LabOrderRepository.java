package com.ocnilentes.mediagenda.modules.order.domain.port;

import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrder;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrderStatus;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderDateType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface LabOrderRepository {

    /**
     * Orders whose sale or arrival date is between both dates (inclusive), newest first by that date.
     * A null query or status means any.
     */
    List<LabOrder> search(
            OrderDateType dateType,
            LocalDate from,
            LocalDate to,
            String normalizedQuery,
            LabOrderStatus status
    );

    Optional<LabOrder> findById(String id);

    Optional<LabOrder> findByOrderNumber(String orderNumber);

    Set<String> findExistingOrderNumbers(Collection<String> orderNumbers);

    List<LabOrder> insertAll(List<LabOrder> orders);

    LabOrder update(LabOrder order);

    /**
     * Orders still waiting to be picked up that arrived on or after the given date.
     */
    List<LabOrder> findReadyArrivedSince(LocalDate from);

    /**
     * Delivered orders whose delivery time is in [from, to), oldest delivery first.
     */
    List<LabOrder> findDeliveredBetween(Instant from, Instant to);
}
