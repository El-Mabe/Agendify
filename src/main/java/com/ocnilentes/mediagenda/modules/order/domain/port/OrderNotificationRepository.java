package com.ocnilentes.mediagenda.modules.order.domain.port;

import com.ocnilentes.mediagenda.modules.order.domain.model.OrderNotification;
import java.util.Collection;
import java.util.List;

public interface OrderNotificationRepository {

    List<OrderNotification> findByOrderIds(Collection<String> orderIds);

    OrderNotification save(OrderNotification notification);
}
