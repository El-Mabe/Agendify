package com.ocnilentes.mediagenda.modules.auth.application;

import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import com.ocnilentes.mediagenda.shared.config.PanelProperties;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Creates the initial panel SUPER_ADMIN from PANEL_ADMIN_USERNAME / PANEL_ADMIN_PASSWORD.
 * If that user already exists it is promoted to SUPER_ADMIN while no active SUPER_ADMIN exists;
 * its password is never changed.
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
        Optional<PanelUser> existing = userRepository.findByUsername(username);
        if (existing.isPresent()) {
            promoteIfNoSuperAdmin(existing.get());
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
                PanelRole.SUPER_ADMIN,
                null,
                true
        ));
        log.info("Panel bootstrap super admin '{}' created", username);
    }

    private void promoteIfNoSuperAdmin(PanelUser user) {
        if (user.role() == PanelRole.SUPER_ADMIN
                || userRepository.countActiveByRole(PanelRole.SUPER_ADMIN) > 0) {
            return;
        }
        userRepository.save(new PanelUser(
                user.id(),
                user.username(),
                user.passwordHash(),
                user.displayName(),
                PanelRole.SUPER_ADMIN,
                null,
                true
        ));
        log.info("Panel bootstrap user '{}' promoted to super admin", user.username());
    }
}
