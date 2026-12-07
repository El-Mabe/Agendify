package com.ocnilentes.mediagenda.modules.order.outbound.persistence;

import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrder;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrderStatus;
import com.ocnilentes.mediagenda.shared.util.TextNormalizer;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "lab_orders")
public class LabOrderJpaEntity {

    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "order_number", length = 40, nullable = false, unique = true)
    private String orderNumber;

    @Column(name = "laboratory", length = 120, nullable = false)
    private String laboratory;

    @Column(name = "sale_date", nullable = false)
    private LocalDate saleDate;

    @Column(name = "arrival_date", nullable = false)
    private LocalDate arrivalDate;

    @Column(name = "patient_name", length = 200, nullable = false)
    private String patientName;

    @Column(name = "phone", length = 30, nullable = false)
    private String phone;

    @Column(name = "lens_type", length = 120, nullable = false)
    private String lensType;

    @Column(name = "cost", nullable = false)
    private long cost;

    @Column(name = "price", nullable = false)
    private long price;

    @Column(name = "profit", nullable = false)
    private long profit;

    @Column(name = "storage_slot", length = 20)
    private String storageSlot;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 20, nullable = false)
    private LabOrderStatus status;

    @Column(name = "search_text", length = 400, nullable = false)
    private String searchText;

    @Column(name = "created_by", length = 64)
    private String createdBy;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "delivered_by", length = 64)
    private String deliveredBy;

    @Column(name = "seller_id", length = 64)
    private String sellerId;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected LabOrderJpaEntity() {
    }

    static LabOrderJpaEntity create(LabOrder order) {
        LabOrderJpaEntity entity = new LabOrderJpaEntity();
        entity.id = order.id();
        entity.orderNumber = order.orderNumber();
        entity.laboratory = order.laboratory();
        entity.saleDate = order.saleDate();
        entity.arrivalDate = order.arrivalDate();
        entity.patientName = order.patientName();
        entity.phone = order.phone();
        entity.lensType = order.lensType();
        entity.cost = order.cost();
        entity.price = order.price();
        entity.createdBy = order.createdBy();
        entity.applyMutableFields(order);
        return entity;
    }

    /**
     * Only storage slot, delivery data and seller change after an order arrives.
     */
    void applyMutableFields(LabOrder order) {
        storageSlot = order.storageSlot();
        status = order.status();
        deliveredAt = order.deliveredAt();
        deliveredBy = order.deliveredBy();
        sellerId = order.sellerId();
    }

    LabOrder toDomain() {
        return new LabOrder(id, orderNumber, laboratory, saleDate, arrivalDate, patientName, phone, lensType,
                cost, price, storageSlot, status, createdBy, deliveredAt, deliveredBy, sellerId);
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
        refreshDerivedFields();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
        refreshDerivedFields();
    }

    private void refreshDerivedFields() {
        profit = price - cost;
        searchText = TextNormalizer.forSearch(orderNumber + " " + patientName + " " + phone);
    }
}
