package com.ocnilentes.mediagenda.modules.order.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrder;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrderStatus;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderNotification;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderNotificationStatus;
import com.ocnilentes.mediagenda.modules.order.domain.port.LabOrderRepository;
import com.ocnilentes.mediagenda.modules.order.domain.port.OrderNotificationRepository;
import com.ocnilentes.mediagenda.modules.whatsapp.domain.port.WhatsappMessageClient;
import com.ocnilentes.mediagenda.shared.config.OrderNotificationProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class OrderNotificationServiceTest {

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    // Jueves 2026-12-03, 10:00 en Bogotá.
    private static final Instant NOW = Instant.parse("2026-12-03T15:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 3);
    // Martes 2026-12-08, Inmaculada Concepción.
    private static final Set<LocalDate> HOLIDAYS = Set.of(LocalDate.of(2026, 12, 8));

    private final LabOrderRepository orders = mock(LabOrderRepository.class);
    private final OrderNotificationRepository notifications = mock(OrderNotificationRepository.class);
    private final WhatsappMessageClient whatsapp = mock(WhatsappMessageClient.class);
    private final List<OrderNotification> history = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(notifications.findByOrderIds(anyCollection())).thenReturn(history);
        when(notifications.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(whatsapp.sendTemplate(anyString(), anyString(), anyString(), anyList())).thenReturn("wamid.1");
    }

    @Test
    void sendsReadyNoticeWithFirstNameAndOrderNumber() {
        givenOrderArrived(0);

        OrderNotificationService.RunResult result = service(true, NOW).dispatchDue();

        assertEquals(1, result.sent());
        verify(whatsapp).sendTemplate("573001112233", "orden_lista", "es_CO", List.of("Ana", "OC-1"));
        OrderNotification saved = savedNotification();
        assertEquals(0, saved.stage());
        assertEquals(OrderNotificationStatus.SENT, saved.status());
        assertEquals("wamid.1", saved.metaMessageId());
        assertEquals(1, saved.attempts());
    }

    @Test
    void sendsNothingWhenDisabled() {
        givenOrderArrived(0);

        assertFalse(service(false, NOW).dispatchDue().ran());
        verify(whatsapp, never()).sendTemplate(anyString(), anyString(), anyString(), anyList());
    }

    @Test
    void sendsNothingOutsideTheWindow() {
        givenOrderArrived(0);

        // 17:00 en Bogotá: la ventana termina a las 17.
        assertEquals("outside-window", service(true, Instant.parse("2026-12-03T22:00:00Z")).dispatchDue().reason());
        // Domingo 2026-12-06 a las 10:00.
        assertEquals("outside-window", service(true, Instant.parse("2026-12-06T15:00:00Z")).dispatchDue().reason());
        // Festivo 2026-12-08 a las 10:00.
        assertEquals("outside-window", service(true, Instant.parse("2026-12-08T15:00:00Z")).dispatchDue().reason());
        verify(whatsapp, never()).sendTemplate(anyString(), anyString(), anyString(), anyList());
    }

    @Test
    void sendsFirstReminderThreeDaysAfterArrival() {
        givenOrderArrived(3);
        history.add(sent(0, 3));

        service(true, NOW).dispatchDue();

        verify(whatsapp).sendTemplate("573001112233", "orden_recordatorio", "es_CO", List.of("Ana", "OC-1"));
        assertEquals(1, savedNotification().stage());
    }

    @Test
    void waitsUntilTheReminderDay() {
        givenOrderArrived(2);
        history.add(sent(0, 2));

        service(true, NOW).dispatchDue();

        verify(whatsapp, never()).sendTemplate(anyString(), anyString(), anyString(), anyList());
    }

    @Test
    void sendsSecondReminderSevenDaysAfterArrivalAndThenStops() {
        givenOrderArrived(7);
        history.add(sent(0, 7));
        history.add(sent(1, 4));

        service(true, NOW).dispatchDue();
        assertEquals(2, savedNotification().stage());

        history.add(sent(2, 1));
        service(true, NOW).dispatchDue();
        verify(notifications).save(any());
    }

    @Test
    void sendsAtMostOneMessagePerOrderPerDay() {
        givenOrderArrived(7);
        history.add(sent(0, 7));
        history.add(sent(1, 0));

        service(true, NOW).dispatchDue();

        verify(whatsapp, never()).sendTemplate(anyString(), anyString(), anyString(), anyList());
    }

    @Test
    void keepsFailedNoticeForRetryUntilMaxAttempts() {
        givenOrderArrived(0);
        when(whatsapp.sendTemplate(anyString(), anyString(), anyString(), anyList()))
                .thenThrow(new IllegalStateException("Meta down"));

        OrderNotificationService.RunResult result = service(true, NOW).dispatchDue();

        assertEquals(1, result.failed());
        OrderNotification failed = savedNotification();
        assertEquals(OrderNotificationStatus.FAILED, failed.status());
        assertEquals("Meta down", failed.errorMessage());
        assertFalse(failed.isFinished(3));
        assertTrue(new OrderNotification(1L, "o-1", 0, OrderNotificationStatus.FAILED, "573001112233",
                "orden_lista", 3, null, "x", null).isFinished(3));
    }

    @Test
    void reminderWaitsWhileReadyNoticeIsBeingRetried() {
        LabOrder order = givenOrderArrived(3);
        history.add(new OrderNotification(5L, order.id(), 0, OrderNotificationStatus.FAILED, "573001112233",
                "orden_lista", 1, null, "Meta down", null));

        service(true, NOW).dispatchDue();

        OrderNotification retried = savedNotification();
        assertEquals(0, retried.stage());
        assertEquals(5L, retried.id());
        assertEquals(2, retried.attempts());
    }

    @Test
    void skipsOrderWithoutWhatsappNumber() {
        orders(order("12", 0));

        OrderNotificationService.RunResult result = service(true, NOW).dispatchDue();

        assertEquals(1, result.skipped());
        assertEquals(OrderNotificationStatus.SKIPPED, savedNotification().status());
        verify(whatsapp, never()).sendTemplate(anyString(), anyString(), anyString(), anyList());
    }

    @Test
    void sendsUntilJustBeforeTheEndHour() {
        givenOrderArrived(0);

        // Jueves 16:59 en Bogotá.
        assertEquals(1, service(true, Instant.parse("2026-12-03T21:59:00Z")).dispatchDue().sent());
    }

    @Test
    void nextNoticesAreNowInsideTheWindow() {
        assertEquals("SENDING", service(true, NOW).nextNotices().status());
    }

    @Test
    void nextNoticesMoveToTheNextSendDay() {
        // Domingo 10:00 → lunes 8:00.
        assertScheduled("2026-12-06T15:00:00Z", LocalDateTime.of(2026, 12, 7, 8, 0));
        // Sábado 17:30 → lunes 8:00.
        assertScheduled("2026-12-05T22:30:00Z", LocalDateTime.of(2026, 12, 7, 8, 0));
        // Lunes 17:30, el martes es festivo → miércoles 8:00.
        assertScheduled("2026-12-07T22:30:00Z", LocalDateTime.of(2026, 12, 9, 8, 0));
        // Jueves 6:00 → ese mismo día a las 8:00.
        assertScheduled("2026-12-03T11:00:00Z", LocalDateTime.of(2026, 12, 3, 8, 0));
    }

    @Test
    void nextNoticesWhenDisabled() {
        assertEquals("DISABLED", service(false, NOW).nextNotices().status());
    }

    private void assertScheduled(String instant, LocalDateTime expected) {
        OrderNotificationService.NoticeSchedule schedule = service(true, Instant.parse(instant)).nextNotices();
        assertEquals("SCHEDULED", schedule.status());
        assertEquals(expected, schedule.at());
    }

    @Test
    void firstNameIsCapitalized() {
        assertEquals("Ana", OrderNotificationService.firstName("  ana maría PÉREZ "));
        assertEquals("Ángela", OrderNotificationService.firstName("ÁNGELA"));
        assertEquals("cliente", OrderNotificationService.firstName(" "));
    }

    private LabOrder givenOrderArrived(int daysAgo) {
        LabOrder order = order("573001112233", daysAgo);
        orders(order);
        return order;
    }

    private void orders(LabOrder order) {
        when(orders.findReadyArrivedSince(any())).thenReturn(List.of(order));
    }

    private static LabOrder order(String phone, int daysAgo) {
        return new LabOrder("o-1", "OC-1", "Lab X", TODAY.minusDays(daysAgo + 5), TODAY.minusDays(daysAgo),
                "ana pérez", phone, "Monofocal", 1000L, 3000, null, LabOrderStatus.READY, "u-1", null, null, null);
    }

    private static OrderNotification sent(int stage, int daysAgo) {
        return new OrderNotification((long) stage + 1, "o-1", stage, OrderNotificationStatus.SENT, "573001112233",
                "x", 1, "wamid", null, NOW.minusSeconds(daysAgo * 86_400L + 60));
    }

    private OrderNotification savedNotification() {
        ArgumentCaptor<OrderNotification> captor = ArgumentCaptor.forClass(OrderNotification.class);
        verify(notifications).save(captor.capture());
        return captor.getValue();
    }

    private OrderNotificationService service(boolean enabled, Instant now) {
        OrderNotificationProperties properties = new OrderNotificationProperties(
                enabled, null, null, null, List.of(3, 7), 8, 17, null, 3);
        return new OrderNotificationService(properties, orders, notifications, whatsapp, () -> HOLIDAYS,
                Clock.fixed(now, BOGOTA));
    }
}
