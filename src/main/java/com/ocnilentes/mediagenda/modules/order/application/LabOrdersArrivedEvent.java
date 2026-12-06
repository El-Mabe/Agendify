package com.ocnilentes.mediagenda.modules.order.application;

import java.util.List;

/**
 * Published inside the transaction that registers arrived orders. {@link OrderNotificationScheduler}
 * listens to it after commit to send the "order ready" notices.
 */
public record LabOrdersArrivedEvent(List<String> orderIds) {
}
