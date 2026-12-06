package com.ocnilentes.mediagenda.modules.appointment.inbound.rest;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ocnilentes.mediagenda.bootstrap.MediAgendaApplication;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.port.AppointmentRepository;
import com.ocnilentes.mediagenda.modules.auth.application.TokenService;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** /api/v1/panel/schedule-blocks with the panel login (replaces the old internal token endpoint). */
@SpringBootTest(classes = MediAgendaApplication.class)
@AutoConfigureMockMvc
class PanelScheduleBlockControllerTest {

    private static final String URL = "/api/v1/panel/schedule-blocks";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PanelUserRepository userRepository;

    @Autowired
    private AppointmentRepository appointmentRepository;

    @Autowired
    private TokenService tokenService;

    @BeforeEach
    void seedUsers() {
        saveIfMissing("sb-admin", PanelRole.ADMIN, null);
        saveIfMissing("sb-reception", PanelRole.RECEPTIONIST, null);
        saveIfMissing("sb-doctor-a", PanelRole.DOCTOR, Consultorio.A);
        saveIfMissing("sb-orders", PanelRole.ORDER_MANAGER, null);
    }

    /** A weekday some weeks ahead, different per test so the shared context does not mix blocks. */
    private static LocalDate weekday(int weeksAhead) {
        return LocalDate.now(ZoneId.of("America/Bogota"))
                .plusWeeks(weeksAhead)
                .with(TemporalAdjusters.next(DayOfWeek.WEDNESDAY));
    }

    @Test
    void receptionCreatesAFullDayBlockAndTheCreatorIsRecorded() throws Exception {
        LocalDate day = weekday(10);
        mockMvc.perform(as("sb-reception", post(URL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + day + "\",\"reason\":\"Cierre\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].date").value(day.toString()))
                .andExpect(jsonPath("$[0].fullDay").value(true))
                .andExpect(jsonPath("$[0].office").doesNotExist())
                .andExpect(jsonPath("$[0].reason").value("Cierre"))
                .andExpect(jsonPath("$[0].createdBy").value("Name sb-reception"));
    }

    @Test
    void doctorSeesOnlyHerOfficeAndBothButCannotCreate() throws Exception {
        LocalDate day = weekday(11);
        create("sb-admin", "{\"date\":\"" + day + "\",\"office\":\"A\",\"startTime\":\"10:00\",\"endTime\":\"11:00\"}");
        create("sb-admin", "{\"date\":\"" + day + "\",\"office\":\"B\",\"startTime\":\"10:00\",\"endTime\":\"11:00\"}");

        mockMvc.perform(as("sb-doctor-a", get(URL)).param("from", day.toString()).param("to", day.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].office", hasItem("A")))
                .andExpect(jsonPath("$[*].office", not(hasItem("B"))));

        mockMvc.perform(as("sb-doctor-a", post(URL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + day + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void otherRolesAndAnonymousAreRejected() throws Exception {
        mockMvc.perform(as("sb-orders", get(URL))).andExpect(status().isForbidden());
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }

    @Test
    void conflictReturns409WithTheAppointments() throws Exception {
        LocalDate day = weekday(12);
        appointmentRepository.save(new Appointment(
                "sb-apt-1", day, LocalTime.of(10, 0), Consultorio.A, "Ana Pérez", "1000000001", "573001112233", null, null
        ));
        mockMvc.perform(as("sb-admin", post(URL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + day + "\",\"startTime\":\"10:00\",\"endTime\":\"11:00\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCHEDULE_BLOCK_CONFLICT"))
                .andExpect(jsonPath("$.details.conflicts[0].time").value("10:00"))
                .andExpect(jsonPath("$.details.conflicts[0].office").value("A"))
                .andExpect(jsonPath("$.details.conflicts[0].patientName").value("Ana Pérez"));
    }

    @Test
    void validationErrorsCarryACode() throws Exception {
        LocalDate day = weekday(13);
        mockMvc.perform(as("sb-admin", post(URL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + day + "\",\"startTime\":\"8am\",\"endTime\":\"09:00\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_BLOCK_TIME"));
        mockMvc.perform(as("sb-admin", post(URL))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2020-01-01\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PAST_DATE"));
    }

    @Test
    void deleteRemovesTheBlockAnd404sTheSecondTime() throws Exception {
        String body = create("sb-admin", "{\"date\":\"" + weekday(14) + "\"}");
        String id = JsonPath.read(body, "$[0].id");
        mockMvc.perform(as("sb-reception", delete(URL + "/" + id))).andExpect(status().isNoContent());
        mockMvc.perform(as("sb-reception", delete(URL + "/" + id)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SCHEDULE_BLOCK_NOT_FOUND"));
    }

    @Test
    void theOldInternalEndpointIsGone() throws Exception {
        mockMvc.perform(get("/api/v1/internal/schedule-blocks").header("X-Schedule-Admin-Token", "anything"))
                .andExpect(status().isNotFound());
    }

    private String create(String userId, String json) throws Exception {
        return mockMvc.perform(as(userId, post(URL)).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private MockHttpServletRequestBuilder as(String userId, MockHttpServletRequestBuilder request) {
        PanelUser user = userRepository.findById(userId).orElseThrow();
        return request.header("Authorization", "Bearer " + tokenService.issue(user));
    }

    private void saveIfMissing(String id, PanelRole role, Consultorio consultorio) {
        if (userRepository.findById(id).isEmpty()) {
            userRepository.save(new PanelUser(id, id, "x", "Name " + id, role, consultorio, true));
        }
    }
}
