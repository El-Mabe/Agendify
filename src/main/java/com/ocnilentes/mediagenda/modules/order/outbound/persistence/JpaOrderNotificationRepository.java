package com.ocnilentes.mediagenda.modules.order.outbound.persistence;

import com.ocnilentes.mediagenda.modules.order.domain.model.OrderNotification;
import com.ocnilentes.mediagenda.modules.order.domain.port.OrderNotificationRepository;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JpaOrderNotificationRepository implements OrderNotificationRepository {

    private final SpringDataOrderNotificationRepository springData;

    public JpaOrderNotificationRepository(SpringDataOrderNotificationRepository springData) {
        this.springData = springData;
    }

    @Override
    public List<OrderNotification> findByOrderIds(Collection<String> orderIds) {
        if (orderIds.isEmpty()) {
            return List.of();
        }
        return springData.findByOrderIdIn(orderIds).stream().map(OrderNotificationJpaEntity::toDomain).toList();
    }

    @Override
    @Transactional
    public OrderNotification save(OrderNotification notification) {
        OrderNotificationJpaEntity entity = notification.id() == null
                ? OrderNotificationJpaEntity.create(notification)
                : springData.findById(notification.id()).orElseThrow();
        if (notification.id() != null) {
            entity.apply(notification);
        }
        return springData.saveAndFlush(entity).toDomain();
    }
}
