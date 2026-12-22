package com.ocnilentes.mediagenda.shared.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "panel")
public record PanelProperties(Jwt jwt, BootstrapAdmin bootstrapAdmin, RateLimit rateLimit, Cors cors) {

    public PanelProperties {
        jwt = jwt == null ? new Jwt(null, null, null) : jwt;
        bootstrapAdmin = bootstrapAdmin == null ? new BootstrapAdmin(null, null, null) : bootstrapAdmin;
        rateLimit = rateLimit == null ? new RateLimit(null, null, null, null) : rateLimit;
        cors = cors == null ? new Cors(null) : cors;
    }

    public record Jwt(String secret, Duration ttl, String issuer) {
        public Jwt {
            ttl = ttl == null ? Duration.ofHours(12) : ttl;
            issuer = issuer == null || issuer.isBlank() ? "agendify" : issuer;
        }
    }

    /**
     * Rate limits: per client IP, except patientLookup, which is per signed-in user.
     *
     * @param useForwardedFor take the client IP from the last X-Forwarded-For entry (set by the
     *                        Railway proxy). Disable when the app is not behind a proxy.
     * @param publicLookup    limit for /api/v1/public/**
     * @param login           limit for login attempts
     * @param patientLookup   limit for the panel patient lookup, so documents cannot be enumerated
     */
    public record RateLimit(Boolean useForwardedFor, Limit publicLookup, Limit login, Limit patientLookup) {
        public RateLimit {
            useForwardedFor = useForwardedFor == null ? Boolean.TRUE : useForwardedFor;
            publicLookup = publicLookup == null ? new Limit(20, null) : publicLookup.withDefault(20);
            login = login == null ? new Limit(10, null) : login.withDefault(10);
            patientLookup = patientLookup == null ? new Limit(60, null) : patientLookup.withDefault(60);
        }
    }

    public record Limit(int maxRequests, Duration window) {
        public Limit {
            window = window == null ? Duration.ofMinutes(1) : window;
        }

        Limit withDefault(int defaultMaxRequests) {
            return maxRequests > 0 ? this : new Limit(defaultMaxRequests, window);
        }
    }

    /**
     * Browser origins allowed to call the panel API (the web panel on GitHub Pages runs on another
     * domain). Empty list: no cross-origin calls are allowed.
     */
    public record Cors(List<String> allowedOrigins) {
        public Cors {
            allowedOrigins = allowedOrigins == null
                    ? List.of()
                    : allowedOrigins.stream().map(String::trim).filter(origin -> !origin.isEmpty()).toList();
        }
    }

    public record BootstrapAdmin(String username, String password, String displayName) {
        public BootstrapAdmin {
            displayName = displayName == null || displayName.isBlank() ? "Administrator" : displayName;
        }
    }
}
