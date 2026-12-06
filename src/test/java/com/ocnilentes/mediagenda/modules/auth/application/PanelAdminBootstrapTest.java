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
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class PanelAdminBootstrapTest {

    private final PanelUserRepository repository = mock(PanelUserRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @Test
    void createsAdminWhenMissing() {
        when(repository.existsByUsername("admin")).thenReturn(false);

        bootstrap(" Admin ", "long-password-1").run(null);

        ArgumentCaptor<PanelUser> saved = ArgumentCaptor.forClass(PanelUser.class);
        verify(repository).save(saved.capture());
        assertEquals("admin", saved.getValue().username());
        assertEquals(PanelRole.ADMIN, saved.getValue().role());
        assertNull(saved.getValue().consultorio());
        assertTrue(encoder.matches("long-password-1", saved.getValue().passwordHash()));
    }

    @Test
    void doesNothingWhenAdminAlreadyExists() {
        when(repository.existsByUsername("admin")).thenReturn(true);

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
        when(repository.existsByUsername("admin")).thenReturn(false);

        bootstrap("admin", "short").run(null);

        verify(repository, never()).save(any());
    }

    private PanelAdminBootstrap bootstrap(String username, String password) {
        PanelProperties properties = new PanelProperties(
                null,
                new PanelProperties.BootstrapAdmin(username, password, null),
                null
        );
        return new PanelAdminBootstrap(properties, repository, encoder);
    }
}
