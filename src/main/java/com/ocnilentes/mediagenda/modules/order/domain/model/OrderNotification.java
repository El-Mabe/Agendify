package com.ocnilentes.mediagenda.modules.order.domain.model;

import java.time.Instant;

/**
 * One WhatsApp notice of an order. Stage 0 is the "order ready" notice; stages 1..n are reminders.
 */
public record OrderNotification(
        Long id,
        String orderId,
        int stage,
        OrderNotificationStatus status,
        String phone,
        String templateName,
        int attempts,
        String metaMessageId,
        String errorMessage,
        Instant sentAt
) {

    public static final int READY_STAGE = 0;

    /** True when nothing else will be tried for this stage. */
    public boolean isFinished(int maxAttempts) {
        return status != OrderNotificationStatus.FAILED || attempts >= maxAttempts;
    }
}
