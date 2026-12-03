package com.ocnilentes.mediagenda.modules.order.application;

import java.util.List;

/**
 * Published after a batch of orders is registered as arrived. Hook for the future
 * "your order is ready" WhatsApp notice; nothing listens to it yet. It is published inside the
 * transaction, so listeners should use {@code @TransactionalEventListener} to run after commit.
 */
public record LabOrdersArrivedEvent(List<String> orderIds) {
}
