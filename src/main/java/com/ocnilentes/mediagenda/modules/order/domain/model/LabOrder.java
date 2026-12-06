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
        long cost,
        long price,
        String storageSlot,
        LabOrderStatus status,
        String createdBy,
        Instant deliveredAt,
        String deliveredBy
) {

    public long profit() {
        return price - cost;
    }

    public LabOrder withStorageSlot(String value) {
        return new LabOrder(id, orderNumber, laboratory, saleDate, arrivalDate, patientName, phone, lensType,
                cost, price, value, status, createdBy, deliveredAt, deliveredBy);
    }

    public LabOrder delivered(Instant at, String by) {
        return new LabOrder(id, orderNumber, laboratory, saleDate, arrivalDate, patientName, phone, lensType,
                cost, price, storageSlot, LabOrderStatus.DELIVERED, createdBy, at, by);
    }
}
