package com.ocnilentes.mediagenda.modules.seller.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ocnilentes.mediagenda.modules.seller.domain.model.Seller;
import com.ocnilentes.mediagenda.modules.seller.domain.port.SellerRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class SellerServiceTest {

    private static final Seller CARLOS = new Seller("s-1", "Carlos", "4", true);

    private final SellerRepository repository = mock(SellerRepository.class);
    private SellerService service;

    @BeforeEach
    void setUp() {
        service = new SellerService(repository);
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.findActiveBySlot(any())).thenReturn(Optional.empty());
        when(repository.findActiveBySlot("4")).thenReturn(Optional.of(CARLOS));
        when(repository.findById("s-1")).thenReturn(Optional.of(CARLOS));
    }

    @Test
    void createsActiveSellerWithTrimmedFields() {
        Seller created = service.create(new SellerService.SellerCommand("  Luis  ", " 5 ", null));

        assertEquals("Luis", created.name());
        assertEquals("5", created.storageSlot());
        assertTrue(created.active());
    }

    @Test
    void slotBelongsToOneActiveSeller() {
        ApiException exception = assertThrows(ApiException.class,
                () -> service.create(new SellerService.SellerCommand("Luis", "4", true)));

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        assertEquals("SELLER_SLOT_TAKEN", exception.getCode());
        verify(repository, never()).save(any());
        // Inactivo sí puede compartir casilla (por ejemplo, el vendedor anterior de esa casilla).
        assertFalse(service.create(new SellerService.SellerCommand("Luis", "4", false)).active());
    }

    @Test
    void updateKeepsUnsentFieldsAndAllowsOwnSlot() {
        Seller updated = service.update("s-1", new SellerService.SellerCommand("Carlos Ruiz", null, null));

        assertEquals("Carlos Ruiz", updated.name());
        assertEquals("4", updated.storageSlot());
        assertTrue(updated.active());
        assertFalse(service.update("s-1", new SellerService.SellerCommand(null, null, false)).active());
    }

    @Test
    void validatesNameSlotAndExistence() {
        assertEquals("INVALID_SELLER_NAME", assertThrows(ApiException.class,
                () -> service.create(new SellerService.SellerCommand(" ", "5", null))).getCode());
        assertEquals("INVALID_STORAGE_SLOT", assertThrows(ApiException.class,
                () -> service.create(new SellerService.SellerCommand("Luis", "x".repeat(21), null))).getCode());
        assertEquals("SELLER_NOT_FOUND", assertThrows(ApiException.class,
                () -> service.update("missing", new SellerService.SellerCommand("Luis", null, null))).getCode());
    }
}
