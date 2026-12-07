package com.ocnilentes.mediagenda.modules.seller.outbound.persistence;

import com.ocnilentes.mediagenda.modules.seller.domain.model.Seller;
import com.ocnilentes.mediagenda.modules.seller.domain.port.SellerRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JpaSellerRepository implements SellerRepository {

    private final SpringDataSellerRepository repository;

    public JpaSellerRepository(SpringDataSellerRepository repository) {
        this.repository = repository;
    }

    @Override
    public List<Seller> findAll() {
        return repository.findAll().stream()
                .map(SellerJpaEntity::toDomain)
                .sorted(Comparator.comparing(Seller::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Override
    public Optional<Seller> findById(String id) {
        return repository.findById(id).map(SellerJpaEntity::toDomain);
    }

    @Override
    public Optional<Seller> findActiveBySlot(String storageSlot) {
        return repository.findByStorageSlotIgnoreCaseAndActiveTrue(storageSlot).stream()
                .findFirst()
                .map(SellerJpaEntity::toDomain);
    }

    @Override
    @Transactional
    public Seller save(Seller seller) {
        // Se actualiza la entidad cargada para no perder created_at.
        SellerJpaEntity entity = repository.findById(seller.id())
                .map(existing -> existing.apply(seller))
                .orElseGet(() -> SellerJpaEntity.fromDomain(seller));
        try {
            return repository.saveAndFlush(entity).toDomain();
        } catch (DataIntegrityViolationException exception) {
            // Otra petición activó la misma casilla entre la validación y el guardado.
            throw ApiException.conflict("SELLER_SLOT_TAKEN", "Another active seller already has that storage slot.");
        }
    }
}
