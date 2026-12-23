package com.ocnilentes.mediagenda.modules.appointment.inbound.rest;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ocnilentes.mediagenda.bootstrap.MediAgendaApplication;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.auth.application.TokenService;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import com.ocnilentes.mediagenda.modules.patient.domain.model.Patient;
import com.ocnilentes.mediagenda.modules.patient.domain.port.PatientRepository;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(classes = MediAgendaApplication.class)
@AutoConfigureMockMvc
class PanelAppointmentControllerTest {

    private static final String BASE = "/api/v1/panel/appointments";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PanelUserRepository userRepository;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private PatientRepository patientRepository;

    @BeforeEach
    void seedUsers() {
        saveIfMissing("pa-receptionist", PanelRole.RECEPTIONIST, null);
        saveIfMissing("pa-doctor-b", PanelRole.DOCTOR, Consultorio.B);
        saveIfMissing("pa-order-manager", PanelRole.ORDER_MANAGER, null);
    }

    @Test
    void createsListsUpdatesAndCancels() throws Exception {
        LocalDate day = mondayInWeeks(10);

        String body = create(day, "08:20", "A", "1000000001", "receptionist")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.date").value(day.toString()))
                .andExpect(jsonPath("$.time").value("08:20"))
                .andExpect(jsonPath("$.office").value("A"))
                .andExpect(jsonPath("$.phone").value("573001112233"))
                .andExpect(jsonPath("$.origin").value("MANUAL"))
                .andExpect(jsonPath("$.attendance").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.id");

        mockMvc.perform(get(BASE).param("from", day.toString()).param("to", day.toString())
                        .header("Authorization", bearer("pa-receptionist")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(id));

        mockMvc.perform(patch(BASE + "/" + id)
                        .header("Authorization", bearer("pa-receptionist"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"patientName":"Ana Perez","documentNumber":"1000000001",
                                 "phone":"3001112233","notes":"Control","attendance":"NO_ASISTIO"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notes").value("Control"))
                .andExpect(jsonPath("$.attendance").value("NO_ASISTIO"))
                .andExpect(jsonPath("$.time").value("08:20"));

        mockMvc.perform(delete(BASE + "/" + id).header("Authorization", bearer("pa-receptionist")))
                .andExpect(status().isNoContent());

        mockMvc.perform(get(BASE).param("from", day.toString())
                        .header("Authorization", bearer("pa-receptionist")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void storesNewPatientsAndNeverChangesExistingOnes() throws Exception {
        LocalDate day = mondayInWeeks(16);
        Patient existing = Patient.basic("1000000009", "Nombre Guardado", "573009998877");
        patientRepository.save(existing);

        create(day, "09:00", "A", "1000000008", "receptionist").andExpect(status().isCreated());
        create(day, "09:20", "A", "1000000009", "receptionist").andExpect(status().isCreated());

        assertEquals(
                Patient.basic("1000000008", "Ana Perez", "573001112233"),
                patientRepository.findByCedula("1000000008").orElseThrow()
        );
        assertEquals(existing, patientRepository.findByCedula("1000000009").orElseThrow());
    }

    @Test
    void additionalIsStoredAndStaysMarkedAfterAnUpdate() throws Exception {
        LocalDate day = mondayInWeeks(17);
        String json = """
                {"date":"%s","time":"12:20","office":"A","patientName":"Ana Perez","documentNumber":"1000000081",
                 "phone":"3001112233","notes":"","attendance":null%s}
                """;
        mockMvc.perform(post(BASE).header("Authorization", bearer("pa-receptionist"))
                        .contentType(MediaType.APPLICATION_JSON).content(json.formatted(day, "")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("SLOT_UNAVAILABLE"));
        String body = mockMvc.perform(post(BASE).header("Authorization", bearer("pa-receptionist"))
                        .contentType(MediaType.APPLICATION_JSON).content(json.formatted(day, ",\"additional\":true")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.additional").value(true))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(patch(BASE + "/" + JsonPath.read(body, "$.id"))
                        .header("Authorization", bearer("pa-receptionist"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"patientName":"Ana Perez","documentNumber":"1000000081",
                                 "phone":"3001112233","notes":"","attendance":"ASISTIO"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.additional").value(true));
        create(day, "08:20", "A", "1000000082", "receptionist")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.additional").value(false));
    }

    @Test
    void takenSlotIsConflictAndDuplicatePatientIsUnprocessable() throws Exception {
        LocalDate day = mondayInWeeks(11);
        create(day, "09:00", "A", "1000000002", "receptionist").andExpect(status().isCreated());

        create(day, "09:00", "A", "1000000003", "receptionist")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_TAKEN"));

        create(day, "09:20", "A", "1000000002", "receptionist")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DUPLICATE_PATIENT_DAY"));
    }

    @Test
    void lunchSlotIsUnprocessable() throws Exception {
        create(mondayInWeeks(12), "12:00", "A", "1000000004", "receptionist")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("SLOT_UNAVAILABLE"));
    }

    @Test
    void doctorOnlySeesOwnOffice() throws Exception {
        LocalDate day = mondayInWeeks(13);
        create(day, "09:00", "A", "1000000005", "receptionist").andExpect(status().isCreated());
        create(day, "09:00", "B", "1000000006", "receptionist").andExpect(status().isCreated());

        mockMvc.perform(get(BASE).param("from", day.toString()).param("office", "A")
                        .header("Authorization", bearer("pa-doctor-b")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].office").value("B"));
    }

    @Test
    void rolesAreEnforced() throws Exception {
        LocalDate day = mondayInWeeks(14);
        mockMvc.perform(get(BASE).param("from", day.toString()).header("Authorization", bearer("pa-order-manager")))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(BASE)
                        .header("Authorization", bearer("pa-doctor-b"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void validationErrorsUse422() throws Exception {
        mockMvc.perform(get(BASE).header("Authorization", bearer("pa-receptionist")))
                .andExpect(status().isUnprocessableContent());

        mockMvc.perform(post(BASE)
                        .header("Authorization", bearer("pa-receptionist"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {"date":"%s","time":"08:00","office":"A","patientName":"Ana 123",
                                 "documentNumber":"1000000007","phone":"3001112233"}
                                """, mondayInWeeks(15))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_PATIENT_NAME"));
    }

    @Test
    void unknownIdIsNotFound() throws Exception {
        mockMvc.perform(delete(BASE + "/missing").header("Authorization", bearer("pa-receptionist")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("APPOINTMENT_NOT_FOUND"));
    }

    private ResultActions create(LocalDate day, String time, String office, String cedula, String user)
            throws Exception {
        return mockMvc.perform(post(BASE)
                .header("Authorization", bearer("pa-" + user))
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("""
                        {"date":"%s","time":"%s","office":"%s","patientName":"Ana Perez",
                         "documentNumber":"%s","phone":"300 111 2233","notes":"","attendance":null}
                        """, day, time, office, cedula)));
    }

    private static LocalDate mondayInWeeks(int weeks) {
        return LocalDate.now(ZoneId.of("America/Bogota"))
                .with(TemporalAdjusters.next(DayOfWeek.MONDAY))
                .plusWeeks(weeks);
    }

    private String bearer(String userId) {
        return "Bearer " + tokenService.issue(userRepository.findById(userId).orElseThrow());
    }

    private void saveIfMissing(String id, PanelRole role, Consultorio office) {
        if (userRepository.findById(id).isEmpty()) {
            userRepository.save(new PanelUser(id, id, "hash", "User " + id, role, office, true));
        }
    }
}
