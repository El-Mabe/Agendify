package com.ocnilentes.mediagenda.modules.report.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrder;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrderStatus;
import com.ocnilentes.mediagenda.modules.order.domain.port.LabOrderRepository;
import com.ocnilentes.mediagenda.modules.seller.domain.model.Seller;
import com.ocnilentes.mediagenda.modules.seller.domain.port.SellerRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CommissionReportServiceTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    // Miércoles 2 de diciembre de 2026, 10:00 en Bogotá: la semana va del sábado 28/11 al viernes 4/12.
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-02T15:00:00Z"), BOGOTA);
    private static final LocalDate SATURDAY = LocalDate.of(2026, 11, 28);
    private static final LocalDate FRIDAY = LocalDate.of(2026, 12, 4);

    private final LabOrderRepository orders = mock(LabOrderRepository.class);
    private final SellerRepository sellers = mock(SellerRepository.class);
    private CommissionReportService service;

    @BeforeEach
    void setUp() {
        service = new CommissionReportService(orders, sellers, new BigDecimal("3"), CLOCK);
        when(sellers.findAll()).thenReturn(List.of(
                new Seller("s-1", "Carlos", "4", true),
                new Seller("s-2", "Ana", "A2", true),
                new Seller("s-old", "Retirado", "9", false)
        ));
    }

    @Test
    void payWeekRunsSaturdayToFriday() {
        assertEquals(new PayWeek(SATURDAY, FRIDAY), PayWeek.containing(SATURDAY));
        assertEquals(new PayWeek(SATURDAY, FRIDAY), PayWeek.containing(FRIDAY));
        assertEquals(new PayWeek(FRIDAY.plusDays(1), FRIDAY.plusDays(7)), PayWeek.containing(FRIDAY.plusDays(1)));
    }

    @Test
    void queriesFromSaturdayMidnightToNextSaturdayMidnightInBogota() {
        when(orders.findDeliveredBetween(any(), any())).thenReturn(List.of());

        CommissionReportService.CommissionReport report = service.weekly(null, null);

        assertEquals(SATURDAY, report.weekStart());
        assertEquals(FRIDAY, report.weekEnd());
        verify(orders).findDeliveredBetween(
                Instant.parse("2026-11-28T05:00:00Z"),
                Instant.parse("2026-12-05T05:00:00Z")
        );
        assertEquals(0, report.totals().orders());
        assertNull(report.unassigned());
    }

    @Test
    void groupsBySellerAtThreePercentByDefault() {
        when(orders.findDeliveredBetween(any(), any())).thenReturn(List.of(
                delivered("OC-1", 100_000, "4", "s-1"),
                delivered("OC-2", 250_000, "4", "s-1"),
                delivered("OC-3", 80_000, "A2", "s-2")
        ));

        CommissionReportService.CommissionReport report = service.weekly(FRIDAY, null);

        assertEquals(new BigDecimal("3"), report.rate());
        assertEquals(new CommissionReportService.Totals(3, 430_000, 12_900), report.totals());
        // Ordenado por nombre.
        assertEquals(List.of("Ana", "Carlos"), report.sellers().stream()
                .map(CommissionReportService.SellerCommission::name).toList());
        CommissionReportService.SellerCommission carlos = report.sellers().get(1);
        assertEquals(2, carlos.orders());
        assertEquals(350_000, carlos.sales());
        assertEquals(10_500, carlos.commission());
        assertEquals("4", carlos.storageSlot());
        assertEquals(List.of(3_000L, 7_500L), carlos.items().stream()
                .map(CommissionReportService.CommissionItem::commission).toList());
    }

    @Test
    void customRateRoundsEachOrderHalfUpAndTotalsAddTheRoundedValues() {
        when(orders.findDeliveredBetween(any(), any())).thenReturn(List.of(
                delivered("OC-1", 1_050, "4", "s-1"),
                delivered("OC-2", 1_050, "4", "s-1")
        ));

        CommissionReportService.CommissionReport report = service.weekly(FRIDAY, new BigDecimal("2.50"));

        // 2,5 % de 1.050 = 26,25 -> 26 por orden; de 1.100 = 27,5 -> 28 (mitad hacia arriba).
        assertEquals(new BigDecimal("2.5"), report.rate());
        assertEquals(52, report.totals().commission());
        assertEquals(26, CommissionReportService.commissionOf(1_050, new BigDecimal("2.5")));
        assertEquals(28, CommissionReportService.commissionOf(1_100, new BigDecimal("2.5")));
    }

    @Test
    void fixedSellerWinsAndOldOrdersFallBackToTheirSlot() {
        when(orders.findDeliveredBetween(any(), any())).thenReturn(List.of(
                // Entregada por el vendedor ya retirado: sigue siendo suya.
                delivered("OC-1", 100_000, "9", "s-old"),
                // Entregada antes de existir el catálogo: se asigna por la casilla (sin distinguir mayúsculas).
                delivered("OC-2", 100_000, " a2 ", null),
                // Casilla de nadie y orden sin casilla: sin asignar.
                delivered("OC-3", 100_000, "77", null),
                delivered("OC-4", 50_000, null, null)
        ));

        CommissionReportService.CommissionReport report = service.weekly(FRIDAY, null);

        assertEquals(List.of("Ana", "Retirado"), report.sellers().stream()
                .map(CommissionReportService.SellerCommission::name).toList());
        assertEquals(2, report.unassigned().orders());
        assertEquals(4_500, report.unassigned().commission());
        assertNull(report.unassigned().sellerId());
        assertEquals(new CommissionReportService.Totals(4, 350_000, 10_500), report.totals());
    }

    @Test
    void rejectsInvalidRates() {
        for (String rate : List.of("0", "-1", "100.01", "3.125")) {
            ApiException exception = assertThrows(ApiException.class,
                    () -> service.weekly(FRIDAY, new BigDecimal(rate)));
            assertEquals("INVALID_RATE", exception.getCode());
        }
        when(orders.findDeliveredBetween(any(), any())).thenReturn(List.of());
        assertEquals(new BigDecimal("10"), service.weekly(FRIDAY, new BigDecimal("10.00")).rate());
    }

    private static LabOrder delivered(String number, long price, String slot, String sellerId) {
        return new LabOrder("id-" + number, number, "Lab X", SATURDAY.minusDays(10), SATURDAY.minusDays(3),
                "Paciente " + number, "573001112233", "Monofocal", 1_000L, price, slot, LabOrderStatus.DELIVERED,
                "u-1", Instant.parse("2026-12-01T15:00:00Z"), "u-2", sellerId);
    }
}
