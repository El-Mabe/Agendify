package com.ocnilentes.mediagenda.modules.seller.outbound.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SpringDataSellerRepository extends JpaRepository<SellerJpaEntity, String> {

    List<SellerJpaEntity> findByStorageSlotIgnoreCaseAndActiveTrue(String storageSlot);
}
