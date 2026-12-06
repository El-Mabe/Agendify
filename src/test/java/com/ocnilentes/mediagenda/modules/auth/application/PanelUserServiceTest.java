package com.ocnilentes.mediagenda.modules.auth.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class PanelUserServiceTest {

    private static final String PASSWORD = "secure-pass-1";

    private final PanelUserRepository repository = mock(PanelUserRepository.class);
    // Coste bajo para que los tests sean rápidos.
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final Map<String, PanelUser> users = new HashMap<>();
    private PanelUserService service;

    @BeforeEach
    void setUp() {
        service = new PanelUserService(repository, encoder);
        when(repository.findById(any())).thenAnswer(invocation ->
                Optional.ofNullable(users.get(invocation.<String>getArgument(0))));
        when(repository.save(any())).thenAnswer(invocation -> {
            PanelUser user = invocation.getArgument(0);
            users.put(user.id(), user);
            return user;
        });
        when(repository.findAll()).thenAnswer(invocation -> List.copyOf(users.values()));
        when(repository.countActiveByRole(any())).thenAnswer(invocation -> users.values().stream()
                .filter(user -> user.active() && user.role() == invocation.getArgument(0))
                .count());

        add("super", PanelRole.SUPER_ADMIN, null);
        add("admin", PanelRole.ADMIN, null);
        add("reception", PanelRole.RECEPTIONIST, null);
        add("doctor", PanelRole.DOCTOR, Consultorio.B);
    }

    @Test
    void superAdminCreatesAdmin() {
        PanelUser created = service.create("super", create("new.admin", PanelRole.ADMIN, null));

        assertEquals("new.admin", created.username());
        assertEquals(PanelRole.ADMIN, created.role());
        assertTrue(created.active());
        assertTrue(encoder.matches(PASSWORD, created.passwordHash()));
    }

    @Test
    void adminCreatesStaffButNotAdmins() {
        PanelUser created = service.create("admin", create(" Ana.Reception ", PanelRole.RECEPTIONIST, null));
        assertEquals("ana.reception", created.username());

        assertForbidden(() -> service.create("admin", create("other.admin", PanelRole.ADMIN, null)));
        assertForbidden(() -> service.create("admin", create("other.super", PanelRole.SUPER_ADMIN, null)));
    }

    @Test
    void staffCannotManageUsers() {
        assertForbidden(() -> service.list("reception"));
        assertForbidden(() -> service.create("doctor", create("x.user", PanelRole.RECEPTIONIST, null)));
    }

    @Test
    void doctorNeedsOfficeAndOthersDropIt() {
        ApiException missing = assertThrows(ApiException.class,
                () -> service.create("admin", create("doc.two", PanelRole.DOCTOR, null)));
        assertEquals("OFFICE_REQUIRED", missing.getCode());

        PanelUser receptionist = service.create("admin", create("rec.two", PanelRole.RECEPTIONIST, Consultorio.A));
        assertNull(receptionist.consultorio());
    }

    @Test
    void validatesUsernamePasswordAndDuplicates() {
        assertEquals("INVALID_USERNAME", assertThrows(ApiException.class,
                () -> service.create("admin", create("a b", PanelRole.RECEPTIONIST, null))).getCode());
        assertEquals("INVALID_PASSWORD", assertThrows(ApiException.class,
                () -> service.create("admin", new PanelUserService.CreateCommand(
                        "short.pass", "1234567", "Name", PanelRole.RECEPTIONIST, null))).getCode());

        when(repository.existsByUsername("taken")).thenReturn(true);
        ApiException duplicate = assertThrows(ApiException.class,
                () -> service.create("admin", create("taken", PanelRole.RECEPTIONIST, null)));
        assertEquals("USERNAME_TAKEN", duplicate.getCode());
        assertEquals(HttpStatus.CONFLICT, duplicate.getStatus());
    }

    @Test
    void adminSeesOnlyStaffAndItself() {
        List<String> visible = service.list("admin").stream().map(PanelUser::id).toList();

        assertTrue(visible.containsAll(List.of("admin", "reception", "doctor")));
        assertFalse(visible.contains("super"));
        assertEquals(4, service.list("super").size());
    }

    @Test
    void adminCannotTouchSuperAdminOrOtherAdmins() {
        add("admin2", PanelRole.ADMIN, null);

        assertEquals("USER_NOT_FOUND", assertThrows(ApiException.class, () -> service.update(
                "admin", "admin2", new PanelUserService.UpdateCommand(null, null, null, false))).getCode());
        assertEquals("USER_NOT_FOUND", assertThrows(ApiException.class,
                () -> service.resetPassword("admin", "super", "new-password-1")).getCode());
    }

    @Test
    void adminCannotPromoteStaffToAdmin() {
        assertForbidden(() -> service.update(
                "admin", "reception", new PanelUserService.UpdateCommand(null, PanelRole.ADMIN, null, null)));
    }

    @Test
    void updateChangesRoleOfficeAndActiveFlag() {
        PanelUser doctor = service.update("admin", "reception",
                new PanelUserService.UpdateCommand("Ana Doctor", PanelRole.DOCTOR, Consultorio.A, null));
        assertEquals(PanelRole.DOCTOR, doctor.role());
        assertEquals(Consultorio.A, doctor.consultorio());
        assertEquals("Ana Doctor", doctor.displayName());

        PanelUser deactivated = service.update("admin", "reception",
                new PanelUserService.UpdateCommand(null, null, null, false));
        assertFalse(deactivated.active());
        // El cambio de rol a doctor conserva el consultorio si no se envía de nuevo.
        assertEquals(Consultorio.A, deactivated.consultorio());
    }

    @Test
    void nobodyChangesOwnRoleOrDeactivatesThemselves() {
        assertEquals("CANNOT_CHANGE_OWN_ACCESS", assertThrows(ApiException.class, () -> service.update(
                "admin", "admin", new PanelUserService.UpdateCommand(null, null, null, false))).getCode());
        assertEquals("CANNOT_CHANGE_OWN_ACCESS", assertThrows(ApiException.class, () -> service.update(
                "super", "super", new PanelUserService.UpdateCommand(null, PanelRole.ADMIN, null, null))).getCode());

        PanelUser renamed = service.update("admin", "admin",
                new PanelUserService.UpdateCommand("New Name", null, null, null));
        assertEquals("New Name", renamed.displayName());
    }

    @Test
    void keepsAtLeastOneActiveSuperAdmin() {
        add("super2", PanelRole.SUPER_ADMIN, null);

        // Con dos super admins, uno puede desactivar al otro.
        service.update("super", "super2", new PanelUserService.UpdateCommand(null, null, null, false));
        assertFalse(users.get("super2").active());

        // El que queda no puede quitarse el rol ni desactivarse: nunca se queda el sistema sin super admin.
        assertThrows(ApiException.class, () -> service.update(
                "super", "super", new PanelUserService.UpdateCommand(null, null, null, false)));
        assertEquals(1, repository.countActiveByRole(PanelRole.SUPER_ADMIN));
    }

    @Test
    void resetAndChangeOwnPassword() {
        service.resetPassword("admin", "reception", "brand-new-pass");
        assertTrue(encoder.matches("brand-new-pass", users.get("reception").passwordHash()));

        ApiException wrong = assertThrows(ApiException.class,
                () -> service.changeOwnPassword("reception", "bad-current", "another-pass-1"));
        assertEquals("INVALID_CURRENT_PASSWORD", wrong.getCode());

        service.changeOwnPassword("reception", "brand-new-pass", "another-pass-1");
        assertTrue(encoder.matches("another-pass-1", users.get("reception").passwordHash()));
    }

    @Test
    void inactiveActorIsRejected() {
        users.put("admin", new PanelUser("admin", "admin", "h", "A", PanelRole.ADMIN, null, false));

        ApiException exception = assertThrows(ApiException.class, () -> service.list("admin"));
        assertEquals(HttpStatus.UNAUTHORIZED, exception.getStatus());
        verify(repository, never()).findAll();
    }

    private void add(String id, PanelRole role, Consultorio office) {
        users.put(id, new PanelUser(id, id, encoder.encode(PASSWORD), "Name " + id, role, office, true));
    }

    private static PanelUserService.CreateCommand create(String username, PanelRole role, Consultorio office) {
        return new PanelUserService.CreateCommand(username, PASSWORD, "Name " + username, role, office);
    }

    private static void assertForbidden(org.junit.jupiter.api.function.Executable executable) {
        ApiException exception = assertThrows(ApiException.class, executable);
        assertEquals(HttpStatus.FORBIDDEN, exception.getStatus());
    }
}
