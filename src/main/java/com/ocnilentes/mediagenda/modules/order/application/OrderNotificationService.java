package com.ocnilentes.mediagenda.modules.order.application;

import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrder;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderNotification;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderNotificationStatus;
import com.ocnilentes.mediagenda.modules.order.domain.port.LabOrderRepository;
import com.ocnilentes.mediagenda.modules.order.domain.port.OrderNotificationRepository;
import com.ocnilentes.mediagenda.modules.whatsapp.application.WhatsappPhoneNormalizer;
import com.ocnilentes.mediagenda.modules.whatsapp.domain.port.WhatsappMessageClient;
import com.ocnilentes.mediagenda.shared.config.OrderNotificationProperties;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Sends the WhatsApp notices of lab orders: "order ready" right after arrival, then one reminder per
 * configured day (e.g. 3 and 7 days after arrival) while the order is not delivered.
 * Only inside the send window; what is missed is sent on the next run inside it.
 */
@Service
public class OrderNotificationService {

    private static final Logger log = LoggerFactory.getLogger(OrderNotificationService.class);
    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/Bogota");
    // Margen para que las órdenes con recordatorios atrasados (p. ej. tras una caída) sigan entrando.
    private static final int LOOKBACK_EXTRA_DAYS = 30;

    private final OrderNotificationProperties properties;
    private final LabOrderRepository orderRepository;
    private final OrderNotificationRepository notificationRepository;
    private final WhatsappMessageClient whatsappClient;
    private final Clock clock;
    // Evita que el envío tras un lote y la tarea programada manden el mismo aviso a la vez (una sola instancia).
    private final ReentrantLock lock = new ReentrantLock();

    @Autowired
    public OrderNotificationService(
            OrderNotificationProperties properties,
            LabOrderRepository orderRepository,
            OrderNotificationRepository notificationRepository,
            WhatsappMessageClient whatsappClient
    ) {
        this(properties, orderRepository, notificationRepository, whatsappClient, Clock.system(CLINIC_ZONE));
    }

    OrderNotificationService(
            OrderNotificationProperties properties,
            LabOrderRepository orderRepository,
            OrderNotificationRepository notificationRepository,
            WhatsappMessageClient whatsappClient,
            Clock clock
    ) {
        this.properties = properties;
        this.orderRepository = orderRepository;
        this.notificationRepository = notificationRepository;
        this.whatsappClient = whatsappClient;
        this.clock = clock;
    }

    public RunResult dispatchDue() {
        if (!properties.enabled()) {
            return RunResult.skipped("disabled");
        }
        ZonedDateTime now = ZonedDateTime.now(clock.withZone(CLINIC_ZONE));
        if (!insideWindow(now)) {
            return RunResult.skipped("outside-window");
        }
        lock.lock();
        try {
            return dispatch(now.toLocalDate());
        } finally {
            lock.unlock();
        }
    }

    boolean insideWindow(ZonedDateTime now) {
        return properties.sendDays().contains(now.getDayOfWeek())
                && now.getHour() >= properties.windowStartHour()
                && now.getHour() < properties.windowEndHour();
    }

    private RunResult dispatch(LocalDate today) {
        int lastReminderDay = properties.reminderDays().isEmpty() ? 0 : properties.reminderDays().getLast();
        List<LabOrder> orders = orderRepository.findReadyArrivedSince(
                today.minusDays(lastReminderDay + LOOKBACK_EXTRA_DAYS));
        Map<String, List<OrderNotification>> byOrder = notificationRepository
                .findByOrderIds(orders.stream().map(LabOrder::id).toList())
                .stream()
                .collect(Collectors.groupingBy(OrderNotification::orderId));

        int sent = 0;
        int failed = 0;
        int skipped = 0;
        for (LabOrder order : orders) {
            List<OrderNotification> history = byOrder.getOrDefault(order.id(), List.of());
            Optional<Integer> stage = nextStage(order, history, today);
            if (stage.isEmpty()) {
                continue;
            }
            OrderNotification previous = history.stream()
                    .filter(notification -> notification.stage() == stage.get())
                    .findFirst()
                    .orElse(null);
            switch (send(order, stage.get(), previous).status()) {
                case SENT -> sent++;
                case FAILED -> failed++;
                case SKIPPED -> skipped++;
            }
        }
        if (sent + failed + skipped > 0) {
            log.info("Order notices date={} sent={} failed={} skipped={}", today, sent, failed, skipped);
        }
        return new RunResult(true, null, sent, failed, skipped);
    }

    /**
     * The stage to send now, if any. One message per order per day, stages in order: a reminder waits
     * while the "ready" notice is still being retried.
     */
    Optional<Integer> nextStage(LabOrder order, List<OrderNotification> history, LocalDate today) {
        boolean sentToday = history.stream().anyMatch(notification -> notification.sentAt() != null
                && notification.sentAt().atZone(CLINIC_ZONE).toLocalDate().equals(today));
        if (sentToday) {
            return Optional.empty();
        }
        List<Integer> reminderDays = properties.reminderDays();
        for (int stage = OrderNotification.READY_STAGE; stage <= reminderDays.size(); stage++) {
            int current = stage;
            Optional<OrderNotification> existing = history.stream()
                    .filter(notification -> notification.stage() == current)
                    .findFirst();
            if (existing.isPresent() && existing.get().isFinished(properties.maxAttempts())) {
                continue;
            }
            boolean due = stage == OrderNotification.READY_STAGE
                    || !order.arrivalDate().plusDays(reminderDays.get(stage - 1)).isAfter(today);
            return due ? Optional.of(stage) : Optional.empty();
        }
        return Optional.empty();
    }

    private OrderNotification send(LabOrder order, int stage, OrderNotification previous) {
        String template = stage == OrderNotification.READY_STAGE
                ? properties.readyTemplate()
                : properties.reminderTemplate();
        Long id = previous == null ? null : previous.id();
        int attempts = previous == null ? 1 : previous.attempts() + 1;

        if (!WhatsappPhoneNormalizer.isLikelyPhone(order.phone())) {
            return notificationRepository.save(new OrderNotification(id, order.id(), stage,
                    OrderNotificationStatus.SKIPPED, order.phone(), template, attempts, null,
                    "Phone is not a WhatsApp number; not sent to Meta.", null));
        }
        String destination = WhatsappPhoneNormalizer.normalize(order.phone());
        try {
            String messageId = whatsappClient.sendTemplate(destination, template, properties.templateLanguage(),
                    List.of(firstName(order.patientName()), order.orderNumber()));
            return notificationRepository.save(new OrderNotification(id, order.id(), stage,
                    OrderNotificationStatus.SENT, destination, template, attempts, messageId, null,
                    clock.instant()));
        } catch (RuntimeException exception) {
            log.warn("Order notice failed order={} stage={} attempt={}", order.orderNumber(), stage, attempts,
                    exception);
            String message = exception.getMessage() == null
                    ? exception.getClass().getSimpleName()
                    : exception.getMessage();
            return notificationRepository.save(new OrderNotification(id, order.id(), stage,
                    OrderNotificationStatus.FAILED, destination, template, attempts, null,
                    message.length() > 500 ? message.substring(0, 500) : message, null));
        }
    }

    /** "ana maría PÉREZ" → "Ana". */
    static String firstName(String fullName) {
        String first = fullName == null ? "" : fullName.trim().split("\\s+")[0];
        if (first.isEmpty()) {
            return "cliente";
        }
        return first.substring(0, 1).toUpperCase(Locale.ROOT) + first.substring(1).toLowerCase(Locale.ROOT);
    }

    public record RunResult(boolean ran, String reason, int sent, int failed, int skipped) {
        static RunResult skipped(String reason) {
            return new RunResult(false, reason, 0, 0, 0);
        }
    }
}
