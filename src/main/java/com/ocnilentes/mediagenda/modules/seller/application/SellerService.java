package com.ocnilentes.mediagenda.modules.seller.application;

import com.ocnilentes.mediagenda.modules.seller.domain.model.Seller;
import com.ocnilentes.mediagenda.modules.seller.domain.port.SellerRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Catalog of salespeople. Each active seller owns one storage slot ("casilla"); a delivered order
 * with that slot earns them commission.
 */
@Service
public class SellerService {

    static final int MAX_NAME_LENGTH = 120;
    static final int MAX_SLOT_LENGTH = 20;

    private final SellerRepository repository;

    public SellerService(SellerRepository repository) {
        this.repository = repository;
    }

    public List<Seller> list() {
        return repository.findAll();
    }

    @Transactional
    public Seller create(SellerCommand command) {
        if (command == null) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "Seller data is missing.");
        }
        boolean active = command.active() == null || command.active();
        Seller seller = new Seller(
                UUID.randomUUID().toString(),
                validateName(command.name()),
                validateSlot(command.storageSlot()),
                active
        );
        if (active) {
            requireSlotFree(seller);
        }
        return repository.save(seller);
    }

    @Transactional
    public Seller update(String id, SellerCommand command) {
        if (command == null) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "Seller data is missing.");
        }
        Seller current = repository.findById(id)
                .orElseThrow(() -> ApiException.notFound("SELLER_NOT_FOUND", "Seller not found."));
        Seller updated = new Seller(
                current.id(),
                command.name() == null ? current.name() : validateName(command.name()),
                command.storageSlot() == null ? current.storageSlot() : validateSlot(command.storageSlot()),
                command.active() == null ? current.active() : command.active()
        );
        if (updated.active()) {
            requireSlotFree(updated);
        }
        return repository.save(updated);
    }

    private void requireSlotFree(Seller seller) {
        repository.findActiveBySlot(seller.storageSlot())
                .filter(other -> !other.id().equals(seller.id()))
                .ifPresent(other -> {
                    throw ApiException.conflict(
                            "SELLER_SLOT_TAKEN",
                            "Another active seller already has that storage slot."
                    );
                });
    }

    private static String validateName(String value) {
        if (!StringUtils.hasText(value) || value.trim().length() > MAX_NAME_LENGTH) {
            throw ApiException.unprocessable(
                    "INVALID_SELLER_NAME",
                    "Name is required (max " + MAX_NAME_LENGTH + " characters)."
            );
        }
        return value.trim();
    }

    private static String validateSlot(String value) {
        if (!StringUtils.hasText(value) || value.trim().length() > MAX_SLOT_LENGTH) {
            throw ApiException.unprocessable(
                    "INVALID_STORAGE_SLOT",
                    "Storage slot is required (max " + MAX_SLOT_LENGTH + " characters)."
            );
        }
        return value.trim();
    }

    /** Null fields keep their current value on update; on create, active defaults to true. */
    public record SellerCommand(String name, String storageSlot, Boolean active) {
    }
}
