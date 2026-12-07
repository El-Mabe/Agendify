package com.ocnilentes.mediagenda.modules.seller.domain.model;

/**
 * A salesperson. Their storage slot ("casilla") is how a delivered order is attributed to them.
 */
public record Seller(String id, String name, String storageSlot, boolean active) {
}
