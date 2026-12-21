package com.ocnilentes.mediagenda.modules.patient.inbound.rest;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ocnilentes.mediagenda.bootstrap.MediAgendaApplication;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.auth.application.TokenService;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import com.ocnilentes.mediagenda.modules.patient.application.PatientService;
import com.ocnilentes.mediagenda.modules.patient.domain.model.FollowUpStatus;
import com.ocnilentes.mediagenda.modules.patient.domain.model.Patient;
import com.ocnilentes.mediagenda.modules.patient.domain.port.PatientRepository;
import com.ocnilentes.mediagenda.shared.config.PanelProperties;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

// El límite en los tests es de 5 consultas por minuto y usuario; cada test usa su propio usuario.
@SpringBootTest(classes = MediAgendaApplication.class)
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class PanelPatientControllerTest {

    private static final String LOOKUP = "/api/v1/panel/patients/lookup";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PanelUserRepository userRepository;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private TokenService tokenService;

    @Test
    void returnsOnlyNameAndNormalizedPhoneWithoutChangingThePatient(CapturedOutput output) throws Exception {
        Patient stored = new Patient("1030000001", "Ana Pérez", "300 123 4567",
                LocalDate.of(2026, 1, 10), LocalDate.of(2026, 12, 10), FollowUpStatus.ACTIVE);
        patientRepository.save(stored);

        lookup("1030000001", token(PanelRole.RECEPTIONIST))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$", aMapWithSize(3)))
                .andExpect(jsonPath("$.found").value(true))
                .andExpect(jsonPath("$.patientName").value("Ana Pérez"))
                .andExpect(jsonPath("$.phone").value("573001234567"));

        assertEquals(stored, patientRepository.findByCedula("1030000001").orElseThrow());
        assertFalse(output.getAll().contains("1030000001"));
        assertFalse(output.getAll().contains("3001234567"));
    }

    @Test
    void unknownPatientIsNotAnError() throws Exception {
        lookup("1030000404", token(PanelRole.RECEPTIONIST))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(content().json("""
                        {"found":false,"patientName":null,"phone":null}
                        """, JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CO.123456789012", "lid:573001234567", "123456789012345", "sin telefono"})
    void hidesStoredValuesThatAreNotPhones(String storedPhone) throws Exception {
        patientRepository.save(Patient.basic("1030000002", "Ana Perez", storedPhone));

        lookup("1030000002", token(PanelRole.RECEPTIONIST))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", aMapWithSize(3)))
                .andExpect(jsonPath("$.patientName").value("Ana Perez"))
                .andExpect(jsonPath("$.phone").value((Object) null));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"documentNumber\":\"12345\"}",
            "{\"documentNumber\":\"10300000019\"}",
            "{\"documentNumber\":\"1.030.000.001\"}",
            "{\"documentNumber\":\"10300abc01\"}",
            "{\"documentNumber\":\"  \"}",
            "{\"documentNumber\":null}",
            "{}",
            ""
    })
    void invalidDocumentNumberIsUnprocessable(String body) throws Exception {
        send(body, token(PanelRole.RECEPTIONIST))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_DOCUMENT_NUMBER"))
                .andExpect(jsonPath("$.path").value(LOOKUP))
                .andExpect(content().string(not(containsString("10300"))));
    }

    @ParameterizedTest
    @EnumSource(PanelRole.class)
    void onlyReceptionAndAdminsCanLookUp(PanelRole role) throws Exception {
        boolean allowed = switch (role) {
            case SUPER_ADMIN, ADMIN, RECEPTIONIST -> true;
            case DOCTOR, ORDER_MANAGER -> false;
        };

        ResultActions result = lookup("1030000404", token(role));

        if (allowed) {
            result.andExpect(status().isOk());
        } else {
            result.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
    }

    @Test
    void requiresAToken() throws Exception {
        mockMvc.perform(post(LOOKUP)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"documentNumber\":\"1030000001\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_INVALID"));
    }

    @Test
    void limitsLookupsPerUserCountingInvalidAndUnknownOnes() throws Exception {
        String token = token(PanelRole.RECEPTIONIST);
        for (int i = 0; i < 3; i++) {
            lookup("103000040" + i, token).andExpect(status().isOk());
        }
        for (int i = 0; i < 2; i++) {
            lookup("12", token).andExpect(status().isUnprocessableContent());
        }

        lookup("1030000404", token)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));

        // Misma IP, otro usuario: no comparte el límite.
        lookup("1030000404", token(PanelRole.RECEPTIONIST)).andExpect(status().isOk());
    }

    @Test
    void auditsUserAndResultWithoutPatientData(CapturedOutput output) throws Exception {
        patientRepository.save(Patient.basic("1030000003", "Zoraida Quintero", "573017654321"));
        PanelUser user = saveUser(PanelRole.RECEPTIONIST);
        String token = tokenService.issue(user);

        lookup("1030000003", token).andExpect(status().isOk());
        lookup("1030000405", token).andExpect(status().isOk());
        lookup("10300000039", token).andExpect(status().isUnprocessableContent());
        send("{}", token).andExpect(status().isUnprocessableContent());
        send("", token).andExpect(status().isUnprocessableContent());
        lookup("1030000003", token).andExpect(status().isTooManyRequests());

        List<String> audit = output.getAll().lines().filter(line -> line.contains(user.id())).toList();
        assertEquals(6, audit.size());
        assertAudit(audit.get(0), "INFO", "Patient lookup user=" + user.id() + " result=FOUND");
        assertAudit(audit.get(1), "INFO", "Patient lookup user=" + user.id() + " result=NOT_FOUND");
        for (String line : audit.subList(2, 5)) {
            assertAudit(line, "INFO", "Patient lookup user=" + user.id() + " result=INVALID");
        }
        assertAudit(audit.get(5), "WARN", "Patient lookup rate limited user=" + user.id());
        for (String secret : List.of("1030000003", "1030000405", "Zoraida", "Quintero", "3017654321")) {
            assertFalse(output.getAll().contains(secret), secret);
        }
    }

    @Test
    void userIdCannotForgeLogLines(CapturedOutput output) {
        PanelPatientController controller = new PanelPatientController(
                mock(PatientService.class), new PanelProperties(null, null, null, null));
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("u-1\r\nFORGED line\u2028x").build();

        controller.lookup(jwt, null, new MockHttpServletResponse());

        assertTrue(output.getAll().contains("Patient lookup user=u-1__FORGED_line_x result=NOT_FOUND"));
    }

    private static void assertAudit(String line, String level, String message) {
        assertTrue(line.contains(level) && line.endsWith(message), line);
    }

    private ResultActions lookup(String documentNumber, String token) throws Exception {
        return send("{\"documentNumber\":\"" + documentNumber + "\"}", token);
    }

    private ResultActions send(String body, String token) throws Exception {
        return mockMvc.perform(post(LOOKUP)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private String token(PanelRole role) {
        return tokenService.issue(saveUser(role));
    }

    private PanelUser saveUser(PanelRole role) {
        String id = "pp-" + UUID.randomUUID();
        Consultorio office = role == PanelRole.DOCTOR ? Consultorio.A : null;
        return userRepository.save(new PanelUser(id, id, "hash", "User", role, office, true));
    }
}
