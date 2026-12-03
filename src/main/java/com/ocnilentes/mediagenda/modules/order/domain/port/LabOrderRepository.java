package com.ocnilentes.mediagenda.modules.order.domain.port;

import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrder;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrderStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface LabOrderRepository {

    /**
     * Orders matching the normalized query (null = any) and status (null = any), newest arrival first.
     */
    List<LabOrder> search(String normalizedQuery, LabOrderStatus status);

    Optional<LabOrder> findById(String id);

    Optional<LabOrder> findByOrderNumber(String orderNumber);

    Set<String> findExistingOrderNumbers(Collection<String> orderNumbers);

    List<LabOrder> insertAll(List<LabOrder> orders);

    LabOrder update(LabOrder order);
}
