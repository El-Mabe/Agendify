package com.ocnilentes.mediagenda.modules.order.domain.model;

public enum OrderNotificationStatus {
    SENT,
    FAILED,
    /** Not sent and never retried (e.g. the phone is not a WhatsApp number). */
    SKIPPED
}
