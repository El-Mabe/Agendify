package com.ocnilentes.mediagenda.modules.order.outbound.persistence;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDataOrderNotificationRepository extends JpaRepository<OrderNotificationJpaEntity, Long> {

    List<OrderNotificationJpaEntity> findByOrderIdIn(Collection<String> orderIds);
}
