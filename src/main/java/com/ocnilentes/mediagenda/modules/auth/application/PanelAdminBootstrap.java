package com.ocnilentes.mediagenda.modules.auth.application;

import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import com.ocnilentes.mediagenda.shared.config.PanelProperties;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Crea el ADMIN inicial del panel a partir de PANEL_ADMIN_USERNAME / PANEL_ADMIN_PASSWORD.
 * Si el usuario ya existe no lo toca (no cambia la contraseña).
 */
@Component
public class PanelAdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PanelAdminBootstrap.class);
    private static final int MIN_PASSWORD_LENGTH = 8;

    private final PanelProperties properties;
    private final PanelUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public PanelAdminBootstrap(
            PanelProperties properties,
            PanelUserRepository userRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        PanelProperties.BootstrapAdmin admin = properties.bootstrapAdmin();
        if (!StringUtils.hasText(admin.username()) || !StringUtils.hasText(admin.password())) {
            return;
        }
        String username = admin.username().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByUsername(username)) {
            return;
        }
        if (admin.password().length() < MIN_PASSWORD_LENGTH) {
            log.error("Panel bootstrap admin not created: password must have at least {} characters",
                    MIN_PASSWORD_LENGTH);
            return;
        }
        userRepository.save(new PanelUser(
                UUID.randomUUID().toString(),
                username,
                passwordEncoder.encode(admin.password()),
                admin.displayName().trim(),
                PanelRole.ADMIN,
                null,
                true
        ));
        log.info("Panel bootstrap admin '{}' created", username);
    }
}
