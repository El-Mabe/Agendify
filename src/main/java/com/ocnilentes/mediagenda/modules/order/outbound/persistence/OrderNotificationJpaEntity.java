package com.ocnilentes.mediagenda.modules.order.outbound.persistence;

import com.ocnilentes.mediagenda.modules.order.domain.model.OrderNotification;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderNotificationStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "lab_order_notifications")
public class OrderNotificationJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", length = 64, nullable = false)
    private String orderId;

    @Column(name = "stage", nullable = false)
    private short stage;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20, nullable = false)
    private OrderNotificationStatus status;

    @Column(name = "phone", length = 30, nullable = false)
    private String phone;

    @Column(name = "template_name", length = 100, nullable = false)
    private String templateName;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "meta_message_id", length = 128)
    private String metaMessageId;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected OrderNotificationJpaEntity() {
    }

    static OrderNotificationJpaEntity create(OrderNotification notification) {
        OrderNotificationJpaEntity entity = new OrderNotificationJpaEntity();
        entity.orderId = notification.orderId();
        entity.stage = (short) notification.stage();
        entity.apply(notification);
        return entity;
    }

    void apply(OrderNotification notification) {
        status = notification.status();
        phone = notification.phone();
        templateName = notification.templateName();
        attempts = notification.attempts();
        metaMessageId = notification.metaMessageId();
        errorMessage = notification.errorMessage();
        sentAt = notification.sentAt();
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    OrderNotification toDomain() {
        return new OrderNotification(id, orderId, stage, status, phone, templateName, attempts,
                metaMessageId, errorMessage, sentAt);
    }
}
