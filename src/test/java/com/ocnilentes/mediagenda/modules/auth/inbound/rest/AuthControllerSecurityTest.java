package com.ocnilentes.mediagenda.modules.auth.inbound.rest;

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
        saveIfMissing("u-doctor", "doctor", PanelRole.DOCTOR, Consultorio.A, true);
        saveIfMissing("u-receptionist", "receptionist", PanelRole.RECEPTIONIST, null, true);
        saveIfMissing("u-inactive", "inactive", PanelRole.ADMIN, null, false);
    }

    @Test
    void loginReturnsTokenAndUserWithOfficeForDoctor() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"Doctor\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.id").value("u-doctor"))
                .andExpect(jsonPath("$.user.name").value("Name doctor"))
                .andExpect(jsonPath("$.user.role").value("DOCTOR"))
                .andExpect(jsonPath("$.user.office").value("A"));
    }

    @Test
    void loginOmitsOfficeForOtherRoles() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"receptionist\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("RECEPTIONIST"))
                .andExpect(jsonPath("$.user.office").doesNotExist());
    }

    @Test
    void loginRejectsWrongPasswordWithSpanishMessage() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"receptionist\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void loginRejectsInactiveUser() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"inactive\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginRejectsEmptyFieldsWith422() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\" \",\"password\":\"\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("MISSING_CREDENTIALS"));
    }

    @Test
    void loginIgnoresStaleBearerToken() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("Authorization", "Bearer expired-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"receptionist\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void meRequiresToken() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_INVALID"));
    }

    @Test
    void meRejectsInvalidToken() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void meReturnsCurrentUser() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", bearer("u-doctor")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("u-doctor"))
                .andExpect(jsonPath("$.role").value("DOCTOR"))
                .andExpect(jsonPath("$.office").value("A"));
    }

    @Test
    void meRejectsDeactivatedUserEvenWithValidToken() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", bearer("u-inactive")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void wrongRoleGets403() throws Exception {
        mockMvc.perform(get("/api/v1/panel/orders").header("Authorization", bearer("u-receptionist")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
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
                "Name " + username,
                role,
                consultorio,
                active
        ));
    }
}
