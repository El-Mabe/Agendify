package com.ocnilentes.mediagenda.shared.config;

import java.time.DayOfWeek;
import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * WhatsApp notices for lab orders: "order ready" and pickup reminders.
 *
 * @param reminderDays  days after arrival when each reminder is sent, in order (e.g. 3, 7)
 * @param windowEndHour exclusive: with 14, nothing is sent from 14:00 on
 * @param sendDays      days of the week when notices can be sent
 * @param maxAttempts   tries per notice when Meta fails
 */
@ConfigurationProperties(prefix = "order-notification")
public record OrderNotificationProperties(
        boolean enabled,
        String readyTemplate,
        String reminderTemplate,
        String templateLanguage,
        List<Integer> reminderDays,
        int windowStartHour,
        int windowEndHour,
        Set<DayOfWeek> sendDays,
        int maxAttempts
) {
    public OrderNotificationProperties {
        if (readyTemplate == null || readyTemplate.isBlank()) {
            readyTemplate = "orden_lista";
        }
        if (reminderTemplate == null || reminderTemplate.isBlank()) {
            reminderTemplate = "orden_recordatorio";
        }
        if (templateLanguage == null || templateLanguage.isBlank()) {
            templateLanguage = "es_CO";
        }
        reminderDays = reminderDays == null
                ? List.of(3, 7)
                : reminderDays.stream().filter(day -> day != null && day > 0).distinct().sorted().toList();
        if (windowStartHour < 0 || windowStartHour > 23) {
            windowStartHour = 8;
        }
        if (windowEndHour <= windowStartHour || windowEndHour > 24) {
            windowEndHour = 14;
        }
        if (sendDays == null || sendDays.isEmpty()) {
            sendDays = Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
                    DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY);
        }
        if (maxAttempts < 1) {
            maxAttempts = 3;
        }
    }
}
