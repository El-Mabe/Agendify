package com.ocnilentes.mediagenda.modules.seller.outbound.persistence;

import com.ocnilentes.mediagenda.modules.seller.domain.model.Seller;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "sellers")
public class SellerJpaEntity {

    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "name", length = 120, nullable = false)
    private String name;

    @Column(name = "storage_slot", length = 20, nullable = false)
    private String storageSlot;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected SellerJpaEntity() {
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    static SellerJpaEntity fromDomain(Seller seller) {
        SellerJpaEntity entity = new SellerJpaEntity();
        entity.id = seller.id();
        return entity.apply(seller);
    }

    SellerJpaEntity apply(Seller seller) {
        name = seller.name();
        storageSlot = seller.storageSlot();
        active = seller.active();
        return this;
    }

    Seller toDomain() {
        return new Seller(id, name, storageSlot, active);
    }
}
