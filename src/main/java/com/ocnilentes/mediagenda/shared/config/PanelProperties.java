package com.ocnilentes.mediagenda.shared.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "panel")
public record PanelProperties(Jwt jwt, BootstrapAdmin bootstrapAdmin) {

    public PanelProperties {
        jwt = jwt == null ? new Jwt(null, null, null) : jwt;
        bootstrapAdmin = bootstrapAdmin == null ? new BootstrapAdmin(null, null, null) : bootstrapAdmin;
    }

    /**
     * @param secret clave HS256 (mínimo 32 bytes). Vacía: se genera una al azar y los tokens
     *               dejan de valer al reiniciar (solo para desarrollo).
     */
    public record Jwt(String secret, Duration ttl, String issuer) {
        public Jwt {
            ttl = ttl == null ? Duration.ofHours(12) : ttl;
            issuer = issuer == null || issuer.isBlank() ? "agendify" : issuer;
        }
    }

    public record BootstrapAdmin(String username, String password, String displayName) {
        public BootstrapAdmin {
            displayName = displayName == null || displayName.isBlank() ? "Administrador" : displayName;
        }
    }
}
