package com.ocnilentes.mediagenda.modules.order.outbound.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ocnilentes.mediagenda.bootstrap.MediAgendaApplication;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrder;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrderStatus;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderNotification;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderNotificationStatus;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderDateType;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

// Corre contra Postgres real: H2 acepta consultas que Postgres rechaza (por ejemplo, nulls sin tipo en LIKE).
@SpringBootTest(classes = MediAgendaApplication.class)
@Testcontainers(disabledWithoutDocker = true)
class PostgresLabOrderRepositoryTest {

    private static final LocalDate ARRIVAL = LocalDate.of(2026, 12, 2);
    private static final LocalDate SALE = LocalDate.of(2026, 11, 28);

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "true");
    }

    @Autowired
    private JpaLabOrderRepository repository;

    @Autowired
    private SpringDataLabOrderRepository springData;

    @Autowired
    private JpaOrderNotificationRepository notifications;

    @BeforeEach
    void cleanDatabase() {
        springData.deleteAll();
        repository.insertAll(List.of(order("OC-1", "Ana Pérez"), order("OC-2", "Luis Gómez")));
    }

    @Test
    void searchesWithoutQueryOrStatus() {
        assertEquals(2, repository.search(OrderDateType.ARRIVAL, ARRIVAL, ARRIVAL, null, null).size());
        assertEquals(2, repository.search(OrderDateType.SALE, SALE, SALE, null, null).size());
    }

    @Test
    void searchesByNormalizedTextAndStatus() {
        List<LabOrder> found = repository.search(OrderDateType.ARRIVAL, ARRIVAL, ARRIVAL, "perez", null);

        assertEquals(1, found.size());
        assertEquals("OC-1", found.getFirst().orderNumber());
        assertEquals(0, repository.search(
                OrderDateType.ARRIVAL, ARRIVAL, ARRIVAL, null, LabOrderStatus.DELIVERED).size());
        assertEquals(2, repository.search(
                OrderDateType.ARRIVAL, ARRIVAL, ARRIVAL, "3001112233", LabOrderStatus.READY).size());
    }

    @Test
    void storesDeliveryAndComputedProfit() {
        LabOrder order = repository.findByOrderNumber("OC-1").orElseThrow();
        LabOrder delivered = repository.update(order.delivered(Instant.parse("2026-12-03T15:00:00Z"), "u-1", null));

        assertEquals(LabOrderStatus.DELIVERED, delivered.status());
        assertEquals("u-1", delivered.deliveredBy());
        assertEquals(2000, repository.findById(order.id()).orElseThrow().profit());
    }

    @Test
    void storesOrderWithoutCostAndUnknownProfit() {
        LabOrder order = order("OC-3", "Sin Costo");
        repository.insertAll(List.of(new LabOrder(order.id(), order.orderNumber(), order.laboratory(), order.saleDate(),
                order.arrivalDate(), order.patientName(), order.phone(), order.lensType(), null, order.price(),
                order.storageSlot(), order.status(), order.createdBy(), null, null, null)));

        LabOrder stored = repository.findByOrderNumber("OC-3").orElseThrow();
        assertNull(stored.cost());
        assertNull(stored.profit());
        assertNull(springData.findById(stored.id()).orElseThrow().toDomain().profit());
    }

    @Test
    void databaseRejectsDuplicateOrderNumber() {
        ApiException exception = assertThrows(ApiException.class,
                () -> repository.insertAll(List.of(order("OC-1", "Otra persona"))));

        assertEquals("DUPLICATE_ORDER_NUMBER", exception.getCode());
    }

    @Test
    void findsOnlyReadyOrdersArrivedSinceDate() {
        LabOrder order = repository.findByOrderNumber("OC-1").orElseThrow();
        repository.update(order.delivered(Instant.parse("2026-12-03T15:00:00Z"), "u-1", null));

        assertEquals(List.of("OC-2"), repository.findReadyArrivedSince(ARRIVAL).stream()
                .map(LabOrder::orderNumber).toList());
        assertEquals(0, repository.findReadyArrivedSince(ARRIVAL.plusDays(1)).size());
    }

    @Test
    void findsDeliveredOrdersInHalfOpenRange() {
        LabOrder order = repository.findByOrderNumber("OC-1").orElseThrow();
        Instant deliveredAt = Instant.parse("2026-12-05T05:00:00Z");
        repository.update(order.delivered(deliveredAt, "u-1", null));

        assertEquals(List.of("OC-1"), repository.findDeliveredBetween(deliveredAt, deliveredAt.plusSeconds(1))
                .stream().map(LabOrder::orderNumber).toList());
        // El fin es exclusivo: una entrega justo en el límite es de la semana siguiente.
        assertEquals(0, repository.findDeliveredBetween(deliveredAt.minusSeconds(60), deliveredAt).size());
    }

    @Test
    void searchesAllDatesSortedByArrivalWithLimit() {
        LabOrder older = order("OC-0", "Ana Antigua");
        repository.insertAll(List.of(new LabOrder(older.id(), older.orderNumber(), older.laboratory(), SALE,
                ARRIVAL.minusDays(10), older.patientName(), older.phone(), older.lensType(), older.cost(),
                older.price(), older.storageSlot(), older.status(), older.createdBy(), null, null, null)));

        assertEquals("OC-0", repository.searchAllDates(null, LabOrderStatus.READY, true, 50)
                .getFirst().orderNumber());
        assertEquals(3, repository.searchAllDates(null, LabOrderStatus.READY, false, 50).size());
        assertEquals("OC-0", repository.searchAllDates(null, null, false, 50).getLast().orderNumber());
        assertEquals(List.of("OC-0"), repository.searchAllDates("antigua", null, false, 50).stream()
                .map(LabOrder::orderNumber).toList());
        assertEquals(1, repository.searchAllDates(null, null, false, 1).size());
        assertEquals(0, repository.searchAllDates(null, LabOrderStatus.DELIVERED, false, 50).size());
    }

    @Test
    void countsPendingOrdersAndOldestArrival() {
        LabOrder order = repository.findByOrderNumber("OC-1").orElseThrow();
        repository.update(order.delivered(Instant.parse("2026-12-03T15:00:00Z"), "u-1", null));

        assertEquals(1, repository.countByStatus(LabOrderStatus.READY));
        assertEquals(1, repository.countReadyArrivedOnOrBefore(ARRIVAL));
        assertEquals(0, repository.countReadyArrivedOnOrBefore(ARRIVAL.minusDays(1)));
        assertEquals(ARRIVAL, repository.oldestReadyArrival().orElseThrow());

        repository.update(repository.findByOrderNumber("OC-2").orElseThrow()
                .delivered(Instant.parse("2026-12-03T15:00:00Z"), "u-1", null));
        assertTrue(repository.oldestReadyArrival().isEmpty());
    }

    @Test
    void storesAndUpdatesNotifications() {
        LabOrder order = repository.findByOrderNumber("OC-1").orElseThrow();
        OrderNotification failed = notifications.save(new OrderNotification(null, order.id(), 0,
                OrderNotificationStatus.FAILED, "573001112233", "orden_lista", 1, null, "Meta down", null));

        notifications.save(new OrderNotification(failed.id(), order.id(), 0, OrderNotificationStatus.SENT,
                "573001112233", "orden_lista", 2, "wamid.1", null, Instant.parse("2026-12-03T15:00:00Z")));

        List<OrderNotification> stored = notifications.findByOrderIds(List.of(order.id()));
        assertEquals(1, stored.size());
        assertEquals(OrderNotificationStatus.SENT, stored.getFirst().status());
        assertEquals(2, stored.getFirst().attempts());
        assertEquals("wamid.1", stored.getFirst().metaMessageId());
    }

    private static LabOrder order(String number, String patient) {
        return new LabOrder(UUID.randomUUID().toString(), number, "Lab X", SALE, ARRIVAL, patient,
                "573001112233", "Monofocal", 1000L, 3000, "4", LabOrderStatus.READY, "u-1", null, null, null);
    }
}
