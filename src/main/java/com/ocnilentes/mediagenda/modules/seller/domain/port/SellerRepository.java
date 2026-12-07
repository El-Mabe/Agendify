package com.ocnilentes.mediagenda.modules.seller.domain.port;

import com.ocnilentes.mediagenda.modules.seller.domain.model.Seller;
import java.util.List;
import java.util.Optional;

public interface SellerRepository {

    /** All sellers, active and inactive, ordered by name. */
    List<Seller> findAll();

    Optional<Seller> findById(String id);

    /** The active seller with that slot, ignoring case. */
    Optional<Seller> findActiveBySlot(String storageSlot);

    Seller save(Seller seller);
}
