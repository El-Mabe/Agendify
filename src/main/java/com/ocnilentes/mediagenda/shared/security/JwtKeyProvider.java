package com.ocnilentes.mediagenda.shared.security;

import com.ocnilentes.mediagenda.shared.config.PanelProperties;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class JwtKeyProvider {

    private static final Logger log = LoggerFactory.getLogger(JwtKeyProvider.class);
    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey key;

    public JwtKeyProvider(PanelProperties properties) {
        String secret = properties.jwt().secret();
        if (!StringUtils.hasText(secret)) {
            // Sin secreto configurado: clave aleatoria. Sirve en desarrollo; en producción definir PANEL_JWT_SECRET.
            log.warn("PANEL_JWT_SECRET is not set: using a random key, panel tokens will not survive a restart");
            byte[] random = new byte[MIN_SECRET_BYTES];
            new SecureRandom().nextBytes(random);
            this.key = new SecretKeySpec(random, "HmacSHA256");
            return;
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("panel.jwt.secret must be at least " + MIN_SECRET_BYTES + " bytes long");
        }
        this.key = new SecretKeySpec(bytes, "HmacSHA256");
    }

    public SecretKey key() {
        return key;
    }
}
