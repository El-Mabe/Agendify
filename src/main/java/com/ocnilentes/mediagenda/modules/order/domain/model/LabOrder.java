package com.ocnilentes.mediagenda.modules.order.domain.model;

import java.time.Instant;
import java.time.LocalDate;

public record LabOrder(
        String id,
        String orderNumber,
        String laboratory,
        LocalDate saleDate,
        LocalDate arrivalDate,
        String patientName,
        String phone,
        String lensType,
        Long cost,
        long price,
        String storageSlot,
        LabOrderStatus status,
        String createdBy,
        Instant deliveredAt,
        String deliveredBy,
        String sellerId
) {

    /**
     * Price minus cost; null while the cost is unknown (it is optional when the order is registered).
     */
    public Long profit() {
        return cost == null ? null : price - cost;
    }

    public LabOrder withStorageSlot(String value) {
        return new LabOrder(id, orderNumber, laboratory, saleDate, arrivalDate, patientName, phone, lensType,
                cost, price, value, status, createdBy, deliveredAt, deliveredBy, sellerId);
    }

    /**
     * Marks the order delivered and fixes the seller who earns its commission.
     */
    public LabOrder delivered(Instant at, String by, String seller) {
        return new LabOrder(id, orderNumber, laboratory, saleDate, arrivalDate, patientName, phone, lensType,
                cost, price, storageSlot, LabOrderStatus.DELIVERED, createdBy, at, by, seller);
    }
}
