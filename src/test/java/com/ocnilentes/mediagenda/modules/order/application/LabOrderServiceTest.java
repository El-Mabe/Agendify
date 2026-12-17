package com.ocnilentes.mediagenda.modules.order.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrder;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrderStatus;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderDateType;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderSort;
import com.ocnilentes.mediagenda.modules.order.domain.port.LabOrderRepository;
import com.ocnilentes.mediagenda.modules.seller.domain.model.Seller;
import com.ocnilentes.mediagenda.modules.seller.domain.port.SellerRepository;
import com.ocnilentes.mediagenda.shared.config.OrderNotificationProperties;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;

class LabOrderServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-02T15:00:00Z"), ZoneId.of("America/Bogota"));
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

    private final LabOrderRepository repository = mock(LabOrderRepository.class);
    private final SellerRepository sellers = mock(SellerRepository.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private LabOrderService service;

    @BeforeEach
    void setUp() {
        service = new LabOrderService(repository, sellers, publisher, properties(List.of(3, 7)), CLOCK);
        when(sellers.findActiveBySlot("4")).thenReturn(Optional.of(new Seller("s-1", "Carlos", "4", true)));
        when(sellers.findActiveBySlot("9")).thenReturn(Optional.empty());
        when(repository.findExistingOrderNumbers(anyCollection())).thenReturn(Set.of());
        when(repository.insertAll(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(repository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void registersBatchAsReadyArrivingTodayAndPublishesEvent() {
        List<LabOrder> saved = service.registerArrivals(List.of(order("oc-8", "1000"), order("OC-9", "0")), "u-1");

        LabOrder first = saved.getFirst();
        assertEquals("OC-8", first.orderNumber());
        assertEquals(TODAY, first.arrivalDate());
        assertEquals(LabOrderStatus.READY, first.status());
        assertEquals("573001112233", first.phone());
        assertEquals(2000, first.profit());
        assertEquals("u-1", first.createdBy());
        verify(publisher).publishEvent(any(LabOrdersArrivedEvent.class));
    }

    @Test
    void rejectsRepeatedNumberInsideBatchIgnoringCase() {
        ApiException exception = assertThrows(ApiException.class,
                () -> service.registerArrivals(List.of(order("OC-8", "1000"), order("oc-8", "1000")), "u-1"));

        assertEquals(HttpStatus.CONFLICT, exception.getStatus());
        assertEquals("DUPLICATE_ORDER_NUMBER", exception.getCode());
        assertEquals(1, exception.getDetails().get("index"));
        assertEquals("OC-8", exception.getDetails().get("orderNumber"));
        verify(repository, never()).insertAll(any());
    }

    @Test
    void rejectsNumberThatAlreadyExists() {
        when(repository.findExistingOrderNumbers(anyCollection())).thenReturn(Set.of("OC-9"));

        ApiException exception = assertThrows(ApiException.class,
                () -> service.registerArrivals(List.of(order("OC-8", "1000"), order("OC-9", "1000")), "u-1"));

        assertEquals("DUPLICATE_ORDER_NUMBER", exception.getCode());
        assertEquals(1, exception.getDetails().get("index"));
        verify(repository, never()).insertAll(any());
    }

    @Test
    void rejectsDecimalOrNegativeAmounts() {
        ApiException decimal = assertThrows(ApiException.class,
                () -> service.registerArrivals(List.of(order("OC-8", "1000.5")), "u-1"));
        ApiException negative = assertThrows(ApiException.class,
                () -> service.registerArrivals(List.of(order("OC-8", "-1")), "u-1"));

        assertEquals("INVALID_AMOUNT", decimal.getCode());
        assertEquals("cost", decimal.getDetails().get("field"));
        assertEquals("INVALID_AMOUNT", negative.getCode());
    }

    @Test
    void acceptsWholeAmountsWrittenWithDecimals() {
        List<LabOrder> saved = service.registerArrivals(List.of(order("OC-8", "1000.00")), "u-1");

        assertEquals(1000, saved.getFirst().cost());
    }

    @Test
    void costIsOptionalAndThenProfitIsUnknown() {
        LabOrderService.NewOrder withoutCost = new LabOrderService.NewOrder("OC-8", "Lab X", TODAY.minusDays(4),
                "Ana", "3001112233", "Monofocal", null, new BigDecimal("3000"), "4", null);

        LabOrder saved = service.registerArrivals(List.of(withoutCost), "u-1").getFirst();

        assertNull(saved.cost());
        assertNull(saved.profit());
        assertEquals(3000, saved.price());
    }

    @Test
    void priceIsStillRequired() {
        LabOrderService.NewOrder withoutPrice = new LabOrderService.NewOrder("OC-8", "Lab X", TODAY.minusDays(4),
                "Ana", "3001112233", "Monofocal", new BigDecimal("1000"), null, "4", null);

        ApiException exception = assertThrows(ApiException.class,
                () -> service.registerArrivals(List.of(withoutPrice), "u-1"));

        assertEquals("INVALID_AMOUNT", exception.getCode());
        assertEquals("price", exception.getDetails().get("field"));
    }

    @Test
    void rejectsFutureSaleDateAndEmptyBatch() {
        LabOrderService.NewOrder future = new LabOrderService.NewOrder("OC-8", "Lab X", TODAY.plusDays(1),
                "Ana", "3001112233", "Monofocal", BigDecimal.ONE, BigDecimal.TEN, null, null);

        assertEquals("INVALID_SALE_DATE", assertThrows(ApiException.class,
                () -> service.registerArrivals(List.of(future), "u-1")).getCode());
        assertEquals("EMPTY_BATCH", assertThrows(ApiException.class,
                () -> service.registerArrivals(List.of(), "u-1")).getCode());
    }

    @Test
    void registersOrderAlreadyDeliveredWithItsSeller() {
        LabOrder saved = service.registerArrivals(List.of(order("OC-8", "1000", "4", "delivered")), "u-1")
                .getFirst();

        assertEquals(LabOrderStatus.DELIVERED, saved.status());
        assertEquals(TODAY, saved.arrivalDate());
        assertEquals(CLOCK.instant(), saved.deliveredAt());
        assertEquals("u-1", saved.deliveredBy());
        assertEquals("s-1", saved.sellerId());
        verify(publisher, never()).publishEvent(any());
    }

    @Test
    void defaultStatusIsReady() {
        LabOrder saved = service.registerArrivals(List.of(order("OC-8", "1000", "4", null)), "u-1").getFirst();
        LabOrder explicit = service.registerArrivals(List.of(order("OC-9", "1000", null, " ready ")), "u-1")
                .getFirst();

        assertEquals(LabOrderStatus.READY, saved.status());
        assertNull(saved.deliveredAt());
        assertEquals(LabOrderStatus.READY, explicit.status());
    }

    @Test
    void mixedBatchNotifiesOnlyReadyOrders() {
        List<LabOrder> saved = service.registerArrivals(
                List.of(order("OC-8", "1000"), order("OC-9", "1000", "4", "DELIVERED")), "u-1");

        ArgumentCaptor<LabOrdersArrivedEvent> event = ArgumentCaptor.forClass(LabOrdersArrivedEvent.class);
        verify(publisher).publishEvent(event.capture());
        assertEquals(List.of(saved.getFirst().id()), event.getValue().orderIds());
    }

    @Test
    void deliveredOnArrivalRequiresSlot() {
        ApiException exception = assertThrows(ApiException.class, () -> service.registerArrivals(
                List.of(order("OC-8", "1000"), order("OC-9", "1000", " ", "DELIVERED")), "u-1"));

        assertEquals("SLOT_REQUIRED", exception.getCode());
        assertEquals(1, exception.getDetails().get("index"));
        assertEquals("OC-9", exception.getDetails().get("orderNumber"));
        verify(repository, never()).insertAll(any());
    }

    @Test
    void deliveredOnArrivalRequiresActiveSellerSlot() {
        ApiException exception = assertThrows(ApiException.class, () -> service.registerArrivals(
                List.of(order("OC-8", "1000", "9", "DELIVERED")), "u-1"));

        assertEquals("UNKNOWN_SLOT", exception.getCode());
        assertEquals(0, exception.getDetails().get("index"));
        assertEquals("OC-8", exception.getDetails().get("orderNumber"));
        assertEquals("9", exception.getDetails().get("storageSlot"));
        verify(repository, never()).insertAll(any());
    }

    @Test
    void rejectsUnknownArrivalStatus() {
        ApiException exception = assertThrows(ApiException.class, () -> service.registerArrivals(
                List.of(order("OC-8", "1000", "4", "LOST")), "u-1"));

        assertEquals("INVALID_STATUS", exception.getCode());
        assertEquals(0, exception.getDetails().get("index"));
        assertEquals("OC-8", exception.getDetails().get("orderNumber"));
    }

    @Test
    void deliversReadyOrderAndRecordsWhoAndWhen() {
        when(repository.findById("o-1")).thenReturn(Optional.of(existing(LabOrderStatus.READY)));

        LabOrder updated = service.update("o-1", new LabOrderService.OrderChanges("DELIVERED", false, null), "u-2");

        assertEquals(LabOrderStatus.DELIVERED, updated.status());
        assertEquals(CLOCK.instant(), updated.deliveredAt());
        assertEquals("u-2", updated.deliveredBy());
        assertEquals("4", updated.storageSlot());
        assertEquals("s-1", updated.sellerId());
    }

    @Test
    void deliveryUsesSlotSentInSameRequest() {
        when(sellers.findActiveBySlot("7")).thenReturn(Optional.of(new Seller("s-7", "Luis", "7", true)));
        when(repository.findById("o-1")).thenReturn(Optional.of(existing(LabOrderStatus.READY)));

        LabOrder updated = service.update("o-1", new LabOrderService.OrderChanges("DELIVERED", true, " 7 "), "u-2");

        assertEquals("7", updated.storageSlot());
        assertEquals("s-7", updated.sellerId());
    }

    @Test
    void cannotDeliverWithoutSlot() {
        when(repository.findById("o-1")).thenReturn(Optional.of(existing(LabOrderStatus.READY)));

        ApiException exception = assertThrows(ApiException.class,
                () -> service.update("o-1", new LabOrderService.OrderChanges("DELIVERED", true, ""), "u-2"));

        assertEquals("SLOT_REQUIRED", exception.getCode());
        verify(repository, never()).update(any());
    }

    @Test
    void cannotDeliverWithSlotOfNoActiveSeller() {
        when(repository.findById("o-1")).thenReturn(Optional.of(existing(LabOrderStatus.READY)));

        ApiException exception = assertThrows(ApiException.class,
                () -> service.update("o-1", new LabOrderService.OrderChanges("DELIVERED", true, "9"), "u-2"));

        assertEquals("UNKNOWN_SLOT", exception.getCode());
        assertEquals("9", exception.getDetails().get("storageSlot"));
        verify(repository, never()).update(any());
    }

    @Test
    void deliveredOrderSlotIsLocked() {
        when(repository.findById("o-1")).thenReturn(Optional.of(existing(LabOrderStatus.DELIVERED)));

        ApiException exception = assertThrows(ApiException.class,
                () -> service.update("o-1", new LabOrderService.OrderChanges(null, true, "5"), "u-2"));

        assertEquals("ORDER_LOCKED", exception.getCode());
        verify(repository, never()).update(any());
        // Reenviar la misma casilla no es un cambio.
        assertEquals("4", service.update("o-1", new LabOrderService.OrderChanges(null, true, "4"), "u-2")
                .storageSlot());
    }

    @Test
    void deliveredOrderCannotGoBackToReady() {
        when(repository.findById("o-1")).thenReturn(Optional.of(existing(LabOrderStatus.DELIVERED)));

        ApiException exception = assertThrows(ApiException.class,
                () -> service.update("o-1", new LabOrderService.OrderChanges("READY", false, null), "u-2"));

        assertEquals("INVALID_STATUS_TRANSITION", exception.getCode());
        verify(repository, never()).update(any());
    }

    @Test
    void clearsStorageSlotWhenSentEmpty() {
        when(repository.findById("o-1")).thenReturn(Optional.of(existing(LabOrderStatus.READY)));

        LabOrder updated = service.update("o-1", new LabOrderService.OrderChanges(null, true, " "), "u-2");

        assertNull(updated.storageSlot());
    }

    @Test
    void searchNormalizesAccentsAndPhoneFormatting() {
        service.search(OrderDateType.ARRIVAL, TODAY, TODAY, "  PÉREZ ", null, null);
        service.search(OrderDateType.ARRIVAL, TODAY, TODAY, "300 111-2233", LabOrderStatus.READY, null);
        service.search(OrderDateType.ARRIVAL, TODAY, TODAY, " ", null, null);

        verify(repository).search(OrderDateType.ARRIVAL, TODAY, TODAY, "perez", null);
        verify(repository).search(OrderDateType.ARRIVAL, TODAY, TODAY, "3001112233", LabOrderStatus.READY);
        verify(repository).search(eq(OrderDateType.ARRIVAL), eq(TODAY), eq(TODAY), eq(null), eq(null));
    }

    @Test
    void searchDefaultsToArrivalDateAndSingleDay() {
        service.search(null, TODAY, null, null, null, null);

        verify(repository).search(OrderDateType.ARRIVAL, TODAY, TODAY, null, null);
    }

    @Test
    void searchUsesSaleDateWhenRequested() {
        service.search(OrderDateType.SALE, TODAY.minusDays(7), TODAY, null, null, null);

        verify(repository).search(OrderDateType.SALE, TODAY.minusDays(7), TODAY, null, null);
    }

    @Test
    void searchRequiresAValidBoundedRange() {
        assertEquals("VALIDATION_ERROR", assertThrows(ApiException.class,
                () -> service.search(null, null, TODAY, null, null, null)).getCode());
        assertEquals("INVALID_RANGE", assertThrows(ApiException.class,
                () -> service.search(null, TODAY, TODAY.minusDays(1), null, null, null)).getCode());
        assertEquals("RANGE_TOO_LARGE", assertThrows(ApiException.class,
                () -> service.search(null, TODAY, TODAY.plusDays(LabOrderService.MAX_RANGE_DAYS), null, null, null))
                .getCode());
    }

    @Test
    void searchesAllDatesByQueryNewestFirstByDefault() {
        service.search(null, null, null, "  PÉREZ ", null, null);

        verify(repository).searchAllDates("perez", null, false, LabOrderService.MAX_ALL_DATES_RESULTS);
        verify(repository, never()).search(any(), any(), any(), any(), any());
    }

    @Test
    void searchesAllDatesByStatusOnlyOldestFirst() {
        service.search(null, null, null, null, LabOrderStatus.READY, OrderSort.ARRIVAL_ASC);
        service.search(null, null, null, "OC-8", LabOrderStatus.READY, OrderSort.ARRIVAL_DESC);

        verify(repository).searchAllDates(null, LabOrderStatus.READY, true, 50);
        verify(repository).searchAllDates("oc-8", LabOrderStatus.READY, false, 50);
    }

    @Test
    void searchAllDatesReducesPhoneToDigitsBeforeCheckingLength() {
        service.search(null, null, null, "300 1", null, null);

        verify(repository).searchAllDates("3001", null, false, 50);
    }

    @Test
    void searchAllDatesNeedsQueryOrStatusAndNoRangeFields() {
        assertEquals("VALIDATION_ERROR", assertThrows(ApiException.class,
                () -> service.search(null, null, null, " ", null, null)).getCode());
        assertEquals("QUERY_TOO_SHORT", assertThrows(ApiException.class,
                () -> service.search(null, null, null, "ab", LabOrderStatus.READY, null)).getCode());
        assertEquals("VALIDATION_ERROR", assertThrows(ApiException.class,
                () -> service.search(null, null, TODAY, "perez", null, null)).getCode());
        assertEquals("VALIDATION_ERROR", assertThrows(ApiException.class,
                () -> service.search(OrderDateType.SALE, null, null, "perez", null, null)).getCode());
        verify(repository, never()).searchAllDates(any(), any(), anyBoolean(), anyInt());
    }

    @Test
    void dateRangeSearchIgnoresSort() {
        service.search(null, TODAY, null, null, null, OrderSort.ARRIVAL_ASC);

        verify(repository).search(OrderDateType.ARRIVAL, TODAY, TODAY, null, null);
        verify(repository, never()).searchAllDates(any(), any(), anyBoolean(), anyInt());
    }

    @Test
    void summaryCountsPendingAndOverdueSinceLastReminderDay() {
        when(repository.countByStatus(LabOrderStatus.READY)).thenReturn(63L);
        when(repository.countReadyArrivedOnOrBefore(TODAY.minusDays(7))).thenReturn(5L);
        when(repository.oldestReadyArrival()).thenReturn(Optional.of(LocalDate.of(2026, 11, 1)));

        LabOrderService.OrdersSummary summary = service.summary();

        assertEquals(new LabOrderService.OrdersSummary(63, 5, 7, LocalDate.of(2026, 11, 1)), summary);
    }

    @Test
    void summaryWithoutPendingOrdersHasNoOldestArrival() {
        when(repository.countByStatus(LabOrderStatus.READY)).thenReturn(0L);

        assertEquals(new LabOrderService.OrdersSummary(0, 0, 7, null), service.summary());
    }

    @Test
    void summaryUsesLastConfiguredReminderDayOrSeven() {
        when(repository.countByStatus(LabOrderStatus.READY)).thenReturn(1L);
        when(repository.oldestReadyArrival()).thenReturn(Optional.of(TODAY));
        LabOrderService fiveDays = new LabOrderService(repository, sellers, publisher, properties(List.of(2, 5)), CLOCK);
        LabOrderService noReminders = new LabOrderService(repository, sellers, publisher, properties(List.of()), CLOCK);

        assertEquals(5, fiveDays.summary().overdueDays());
        verify(repository).countReadyArrivedOnOrBefore(TODAY.minusDays(5));
        assertEquals(7, noReminders.summary().overdueDays());
        verify(repository).countReadyArrivedOnOrBefore(TODAY.minusDays(7));
    }

    private static OrderNotificationProperties properties(List<Integer> reminderDays) {
        return new OrderNotificationProperties(false, null, null, null, reminderDays, 8, 17, null, 3);
    }

    private static LabOrderService.NewOrder order(String number, String cost) {
        return order(number, cost, "4", null);
    }

    private static LabOrderService.NewOrder order(String number, String cost, String slot, String status) {
        return new LabOrderService.NewOrder(number, "Lab X", TODAY.minusDays(4), "Ana Pérez", "300 111 2233",
                "Monofocal", new BigDecimal(cost), new BigDecimal("3000"), slot, status);
    }

    private static LabOrder existing(LabOrderStatus status) {
        return new LabOrder("o-1", "OC-7", "Lab X", TODAY.minusDays(4), TODAY, "Ana", "573001112233",
                "Monofocal", 1000L, 3000, "4", status, "u-1", null, null, null);
    }
}
