package com.ocnilentes.mediagenda.shared.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Token del endpoint interno de bloqueos de agenda. Sin token configurado el
 * endpoint responde 503 (no queda abierto).
 */
@ConfigurationProperties(prefix = "schedule-admin")
public record ScheduleAdminProperties(String token) {
}
