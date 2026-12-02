package com.ocnilentes.mediagenda.modules.auth.inbound.rest;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ocnilentes.mediagenda.bootstrap.MediAgendaApplication;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.auth.application.TokenService;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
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
class AuthControllerSecurityTest {

    private static final String PASSWORD = "clave-segura-1";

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
        saveIfMissing("u-doctor", "doctora", PanelRole.DOCTOR, Consultorio.A, true);
        saveIfMissing("u-recepcion", "recepcion", PanelRole.RECEPCION, null, true);
        saveIfMissing("u-inactivo", "inactivo", PanelRole.ADMIN, null, false);
    }

    @Test
    void loginReturnsTokenAndUserWithConsultorioForDoctor() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"Doctora\",\"contrasena\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.usuario.id").value("u-doctor"))
                .andExpect(jsonPath("$.usuario.nombre").value("Nombre doctora"))
                .andExpect(jsonPath("$.usuario.rol").value("DOCTOR"))
                .andExpect(jsonPath("$.usuario.consultorio").value("A"));
    }

    @Test
    void loginOmitsConsultorioForOtherRoles() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"recepcion\",\"contrasena\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.rol").value("RECEPCION"))
                .andExpect(jsonPath("$.usuario.consultorio").doesNotExist());
    }

    @Test
    void loginRejectsWrongPasswordWithSpanishMessage() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"recepcion\",\"contrasena\":\"otra\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Usuario o contraseña incorrectos."));
    }

    @Test
    void loginRejectsInactiveUser() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"inactivo\",\"contrasena\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginRejectsEmptyFieldsWith422() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\" \",\"contrasena\":\"\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.message").value("Escribe el usuario y la contraseña."));
    }

    @Test
    void loginIgnoresStaleBearerToken() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("Authorization", "Bearer token-vencido")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"recepcion\",\"contrasena\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void meRequiresToken() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value(containsString("Inicia sesión")));
    }

    @Test
    void meRejectsInvalidToken() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer no-es-un-jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void meReturnsCurrentUser() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", bearer("u-doctor")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("u-doctor"))
                .andExpect(jsonPath("$.rol").value("DOCTOR"))
                .andExpect(jsonPath("$.consultorio").value("A"));
    }

    @Test
    void meRejectsDeactivatedUserEvenWithValidToken() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", bearer("u-inactivo")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void wrongRoleGets403() throws Exception {
        mockMvc.perform(get("/api/v1/panel/orders").header("Authorization", bearer("u-recepcion")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("No tienes permiso para realizar esta acción."));
    }

    @Test
    void existingRoutesStayPublic() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().is(not(401)))
                .andExpect(status().is(not(403)));
    }

    private String bearer(String userId) {
        PanelUser user = userRepository.findById(userId).orElseThrow();
        return "Bearer " + tokenService.issue(user);
    }

    private void saveIfMissing(String id, String username, PanelRole role, Consultorio consultorio, boolean active) {
        if (userRepository.findById(id).isPresent()) {
            return;
        }
        userRepository.save(new PanelUser(
                id,
                username,
                passwordEncoder.encode(PASSWORD),
                "Nombre " + username,
                role,
                consultorio,
                active
        ));
    }
}
