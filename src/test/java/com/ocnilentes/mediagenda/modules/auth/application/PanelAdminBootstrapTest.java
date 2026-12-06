package com.ocnilentes.mediagenda.modules.auth.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import com.ocnilentes.mediagenda.shared.config.PanelProperties;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class PanelAdminBootstrapTest {

    private final PanelUserRepository repository = mock(PanelUserRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @Test
    void createsSuperAdminWhenMissing() {
        when(repository.findByUsername("admin")).thenReturn(Optional.empty());

        bootstrap(" Admin ", "long-password-1").run(null);

        ArgumentCaptor<PanelUser> saved = ArgumentCaptor.forClass(PanelUser.class);
        verify(repository).save(saved.capture());
        assertEquals("admin", saved.getValue().username());
        assertEquals(PanelRole.SUPER_ADMIN, saved.getValue().role());
        assertNull(saved.getValue().consultorio());
        assertTrue(encoder.matches("long-password-1", saved.getValue().passwordHash()));
    }

    @Test
    void doesNothingWhenSuperAdminAlreadyExists() {
        when(repository.findByUsername("admin")).thenReturn(Optional.of(user(PanelRole.SUPER_ADMIN)));

        bootstrap("admin", "long-password-1").run(null);

        verify(repository, never()).save(any());
    }

    @Test
    void promotesExistingAdminWhenNoSuperAdminExists() {
        PanelUser existing = user(PanelRole.ADMIN);
        when(repository.findByUsername("admin")).thenReturn(Optional.of(existing));
        when(repository.countActiveByRole(PanelRole.SUPER_ADMIN)).thenReturn(0L);

        bootstrap("admin", "another-password").run(null);

        ArgumentCaptor<PanelUser> saved = ArgumentCaptor.forClass(PanelUser.class);
        verify(repository).save(saved.capture());
        assertEquals(PanelRole.SUPER_ADMIN, saved.getValue().role());
        // La contraseña existente nunca se cambia desde las variables de entorno.
        assertEquals(existing.passwordHash(), saved.getValue().passwordHash());
    }

    @Test
    void doesNotPromoteWhenAnotherSuperAdminExists() {
        when(repository.findByUsername("admin")).thenReturn(Optional.of(user(PanelRole.ADMIN)));
        when(repository.countActiveByRole(PanelRole.SUPER_ADMIN)).thenReturn(1L);

        bootstrap("admin", "long-password-1").run(null);

        verify(repository, never()).save(any());
    }

    @Test
    void doesNothingWithoutCredentials() {
        bootstrap("", "").run(null);

        verify(repository, never()).save(any());
    }

    @Test
    void rejectsShortPassword() {
        when(repository.findByUsername("admin")).thenReturn(Optional.empty());

        bootstrap("admin", "short").run(null);

        verify(repository, never()).save(any());
    }

    private PanelUser user(PanelRole role) {
        return new PanelUser("u-1", "admin", "existing-hash", "Admin", role, null, true);
    }

    private PanelAdminBootstrap bootstrap(String username, String password) {
        PanelProperties properties = new PanelProperties(
                null,
                new PanelProperties.BootstrapAdmin(username, password, null),
                null,
                null
        );
        return new PanelAdminBootstrap(properties, repository, encoder);
    }
}
