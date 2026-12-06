package com.ocnilentes.mediagenda.modules.order.application;

import com.ocnilentes.mediagenda.shared.config.OrderNotificationProperties;
import java.time.DayOfWeek;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Runs the order notices: right after a batch of arrivals is saved, and every 15 minutes inside the
 * send window (for reminders, retries and batches registered outside the window).
 */
@Component
public class OrderNotificationScheduler {

    private static final Logger log = LoggerFactory.getLogger(OrderNotificationScheduler.class);

    private final OrderNotificationService service;
    private final OrderNotificationProperties properties;

    public OrderNotificationScheduler(OrderNotificationService service, OrderNotificationProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    /** Shows at startup the configuration in effect, to check the Railway variables were picked up. */
    @EventListener(ApplicationReadyEvent.class)
    public void logConfiguration() {
        String days = properties.sendDays().stream()
                .sorted()
                .map(DayOfWeek::name)
                .collect(Collectors.joining(","));
        log.info("Order notices enabled={} readyTemplate={} reminderTemplate={} language={} sendDays={} "
                        + "window={}:00-{}:00 reminderDays={}",
                properties.enabled(), properties.readyTemplate(), properties.reminderTemplate(),
                properties.templateLanguage(), days, properties.windowStartHour(), properties.windowEndHour(),
                properties.reminderDays());
    }

    // Tras el commit y en otro hilo: la respuesta del lote no espera a Meta ni falla por WhatsApp.
    @TransactionalEventListener
    public void onOrdersArrived(LabOrdersArrivedEvent event) {
        Thread.ofVirtual().name("order-notices").start(() -> {
            OrderNotificationService.RunResult result = service.dispatchDue();
            if (!result.ran()) {
                // Solo aquí: la tarea de cada 15 minutos llenaría el log fuera del horario.
                log.info("Order notices not sent now for {} arrived order(s): {}", event.orderIds().size(),
                        describe(result.reason()));
            }
        });
    }

    @Scheduled(cron = "${order-notification.cron:0 */15 * * * *}", zone = "America/Bogota")
    public void runScheduled() {
        service.dispatchDue();
    }

    private static String describe(String reason) {
        return switch (reason) {
            case "disabled" -> "disabled (set ORDER_NOTIFICATION_ENABLED=true)";
            case "outside-window" -> "outside the send window; they go out on the next run inside it";
            default -> reason;
        };
    }
}
