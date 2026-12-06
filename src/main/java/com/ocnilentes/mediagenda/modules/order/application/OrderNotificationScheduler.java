package com.ocnilentes.mediagenda.modules.order.application;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Runs the order notices: right after a batch of arrivals is saved, and every 15 minutes inside the
 * send window (for reminders, retries and batches registered outside the window).
 */
@Component
public class OrderNotificationScheduler {

    private final OrderNotificationService service;

    public OrderNotificationScheduler(OrderNotificationService service) {
        this.service = service;
    }

    // Tras el commit y en otro hilo: la respuesta del lote no espera a Meta ni falla por WhatsApp.
    @TransactionalEventListener
    public void onOrdersArrived(LabOrdersArrivedEvent event) {
        Thread.ofVirtual().name("order-notices").start(service::dispatchDue);
    }

    @Scheduled(cron = "${order-notification.cron:0 */15 * * * *}", zone = "America/Bogota")
    public void runScheduled() {
        service.dispatchDue();
    }
}
