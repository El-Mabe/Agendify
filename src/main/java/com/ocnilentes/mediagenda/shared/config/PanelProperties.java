package com.ocnilentes.mediagenda.shared.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "panel")
public record PanelProperties(Jwt jwt, BootstrapAdmin bootstrapAdmin, PublicLookup publicLookup) {

    public PanelProperties {
        jwt = jwt == null ? new Jwt(null, null, null) : jwt;
        bootstrapAdmin = bootstrapAdmin == null ? new BootstrapAdmin(null, null, null) : bootstrapAdmin;
        publicLookup = publicLookup == null ? new PublicLookup(0, null, null) : publicLookup;
    }

    public record Jwt(String secret, Duration ttl, String issuer) {
        public Jwt {
            ttl = ttl == null ? Duration.ofHours(12) : ttl;
            issuer = issuer == null || issuer.isBlank() ? "agendify" : issuer;
        }
    }

    /**
     * Rate limit of the public order lookup, per client IP.
     *
     * @param useForwardedFor take the client IP from the last X-Forwarded-For entry (set by the
     *                        Railway proxy). Disable when the app is not behind a proxy.
     */
    public record PublicLookup(int maxRequests, Duration window, Boolean useForwardedFor) {
        public PublicLookup {
            maxRequests = maxRequests <= 0 ? 20 : maxRequests;
            window = window == null ? Duration.ofMinutes(1) : window;
            useForwardedFor = useForwardedFor == null ? Boolean.TRUE : useForwardedFor;
        }
    }

    public record BootstrapAdmin(String username, String password, String displayName) {
        public BootstrapAdmin {
            displayName = displayName == null || displayName.isBlank() ? "Administrator" : displayName;
        }
    }
}
