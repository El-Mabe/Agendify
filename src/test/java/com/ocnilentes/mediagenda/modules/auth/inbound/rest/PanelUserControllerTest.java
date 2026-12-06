package com.ocnilentes.mediagenda.modules.auth.inbound.rest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ocnilentes.mediagenda.bootstrap.MediAgendaApplication;
import com.ocnilentes.mediagenda.modules.auth.application.TokenService;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(classes = MediAgendaApplication.class)
@AutoConfigureMockMvc
class PanelUserControllerTest {

    private static final String PASSWORD = "secure-pass-1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PanelUserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private TokenService tokenService;

    @BeforeEach
    void seedUsers() {
        // save() inserta o actualiza: cada test arranca con estos usuarios en su estado inicial.
        save("pu-super", "pu.super", PanelRole.SUPER_ADMIN, true);
        save("pu-admin", "pu.admin", PanelRole.ADMIN, true);
        save("pu-reception", "pu.reception", PanelRole.RECEPTIONIST, true);
    }

    @Test
    void superAdminCreatesAdminAndItCanSignIn() throws Exception {
        String username = "admin." + shortId();
        mockMvc.perform(post("/api/v1/panel/users")
                        .header("Authorization", bearer("pu-super"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s","name":"Sede Norte","role":"ADMIN"}
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value(username))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.password").doesNotExist());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("ADMIN"));
    }

    @Test
    void adminCreatesDoctorButNotAdmin() throws Exception {
        mockMvc.perform(post("/api/v1/panel/users")
                        .header("Authorization", bearer("pu-admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"doc.%s","password":"%s","name":"Dra. Ruiz","role":"DOCTOR","office":"B"}
                                """.formatted(shortId(), PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.office").value("B"));

        mockMvc.perform(post("/api/v1/panel/users")
                        .header("Authorization", bearer("pu-admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"adm.%s","password":"%s","name":"Otro","role":"ADMIN"}
                                """.formatted(shortId(), PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void staffGets403OnUserManagement() throws Exception {
        mockMvc.perform(get("/api/v1/panel/users").header("Authorization", bearer("pu-reception")))
                .andExpect(status().isForbidden());
    }

    @Test
    void deactivatedUserLosesAccessImmediately() throws Exception {
        String token = bearer("pu-reception");
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", token))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/panel/users/pu-reception")
                        .header("Authorization", bearer("pu-admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        // El token sigue vigente por fecha, pero el usuario ya no está activo.
        mockMvc.perform(get("/api/v1/panel/appointments?from=2026-12-07").header("Authorization", token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_INVALID"));
    }

    @Test
    void roleChangeForcesNewSignIn() throws Exception {
        String oldToken = bearer("pu-reception");

        mockMvc.perform(patch("/api/v1/panel/users/pu-reception")
                        .header("Authorization", bearer("pu-admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ORDER_MANAGER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ORDER_MANAGER"));

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", oldToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", bearer("pu-reception")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ORDER_MANAGER"));
    }

    @Test
    void superAdminKeepsAccessToEveryPanelArea() throws Exception {
        mockMvc.perform(get("/api/v1/panel/appointments?from=2026-12-07").header("Authorization", bearer("pu-super")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/panel/users").header("Authorization", bearer("pu-super")))
                .andExpect(status().isOk());
    }

    @Test
    void userChangesOwnPassword() throws Exception {
        mockMvc.perform(post("/api/v1/auth/password")
                        .header("Authorization", bearer("pu-reception"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"wrong-pass\",\"newPassword\":\"new-secure-pass\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_CURRENT_PASSWORD"));

        mockMvc.perform(post("/api/v1/auth/password")
                        .header("Authorization", bearer("pu-reception"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"new-secure-pass\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"pu.reception\",\"password\":\"new-secure-pass\"}"))
                .andExpect(status().isOk());
    }

    private String bearer(String userId) {
        PanelUser user = userRepository.findById(userId).orElseThrow();
        return "Bearer " + tokenService.issue(user);
    }

    private void save(String id, String username, PanelRole role, boolean active) {
        userRepository.save(new PanelUser(
                id,
                username,
                passwordEncoder.encode(PASSWORD),
                "Name " + username,
                role,
                null,
                active
        ));
    }

    private static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
