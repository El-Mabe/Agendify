package com.ocnilentes.mediagenda.modules.appointment.inbound.rest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ocnilentes.mediagenda.bootstrap.MediAgendaApplication;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ColombianHolidays;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(classes = MediAgendaApplication.class)
@AutoConfigureMockMvc
class PanelScheduleExceptionControllerTest {

    private static final String URL = "/api/v1/panel/schedule-exceptions";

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
        saveIfMissing("se-reception", PanelRole.RECEPTIONIST, null);
        saveIfMissing("se-doctor-a", PanelRole.DOCTOR, Consultorio.A);
        saveIfMissing("se-orders", PanelRole.ORDER_MANAGER, null);
    }

    /** Un miércoles hábil distinto por prueba. */
    private static LocalDate workday(int weeksAhead) {
        LocalDate today = LocalDate.now(ZoneId.of("America/Bogota"));
        LocalDate day = today.plusWeeks(weeksAhead);
        while (day.getDayOfWeek() == DayOfWeek.SUNDAY || ColombianHolidays.around(today).contains(day)) {
            day = day.plusDays(1);
        }
        return day;
    }

    private static String body(LocalDate day, String office, String start, String end) {
        return "{\"date\":\"" + day + "\",\"office\":\"" + office + "\",\"startTime\":\"" + start
                + "\",\"endTime\":\"" + end + "\",\"lunchStart\":\"12:00\",\"lunchEnd\":\"13:00\"}";
    }

    @Test
    void savesReplacesAndOpensTheNewHoursForBooking() throws Exception {
        LocalDate day = workday(6);
        String first = save(body(day, "A", "07:00", "15:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].startTime").value("07:00"))
                .andExpect(jsonPath("$[0].lunchEnd").value("13:00"))
                .andExpect(jsonPath("$[0].updatedBy").value("Name se-reception"))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(first, "$[0].id");
        save(body(day, "A", "06:40", "15:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id));

        mockMvc.perform(as("se-reception", post("/api/v1/panel/appointments"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + day + "\",\"time\":\"06:40\",\"office\":\"A\","
                                + "\"patientName\":\"Ana Perez\",\"documentNumber\":\"1000000071\","
                                + "\"phone\":\"3001112233\"}"))
                .andExpect(status().isCreated());

        // Con una cita a las 06:40 no se puede volver al horario normal.
        mockMvc.perform(as("se-reception", delete(URL + "/" + id)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCHEDULE_EXCEPTION_CONFLICT"))
                .andExpect(jsonPath("$.details.conflicts[0].time").value("06:40"));
    }

    @Test
    void conflictReturns409WithTheAppointments() throws Exception {
        LocalDate day = workday(7);
        appointmentRepository.save(new Appointment(
                "se-apt-1", day, LocalTime.of(16, 0), Consultorio.A, "Ana Pérez", "1000000072", "573001112233", null, null
        ));
        save(body(day, "A", "07:00", "15:00"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCHEDULE_EXCEPTION_CONFLICT"))
                .andExpect(jsonPath("$.details.conflicts[0].patientName").value("Ana Pérez"));
    }

    @Test
    void doctorOnlyReadsHerOfficeAndOthersAreRejected() throws Exception {
        LocalDate day = workday(8);
        save(body(day, "A", "07:00", "15:00")).andExpect(status().isOk());
        save(body(day, "B", "07:00", "15:00")).andExpect(status().isOk());

        mockMvc.perform(as("se-doctor-a", get(URL)).param("from", day.toString()).param("to", day.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].office").value("A"));
        mockMvc.perform(as("se-doctor-a", post(URL)).contentType(MediaType.APPLICATION_JSON)
                .content(body(day, "A", "07:00", "15:00"))).andExpect(status().isForbidden());
        mockMvc.perform(as("se-doctor-a", delete(URL + "/x"))).andExpect(status().isForbidden());
        mockMvc.perform(as("se-orders", get(URL))).andExpect(status().isForbidden());
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }

    @Test
    void nullOfficeSavesBothOffices() throws Exception {
        save(body(workday(10), "A", "07:00", "15:00").replace("\"A\"", "null"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].office").value("A"))
                .andExpect(jsonPath("$[1].office").value("B"))
                .andExpect(jsonPath("$[1].startTime").value("07:00"));
    }

    @Test
    void deleteAndValidationCodes() throws Exception {
        LocalDate day = workday(9);
        String id = JsonPath.read(save(body(day, "B", "07:00", "15:00"))
                .andReturn().getResponse().getContentAsString(), "$[0].id");
        mockMvc.perform(as("se-reception", delete(URL + "/" + id))).andExpect(status().isNoContent());
        mockMvc.perform(as("se-reception", delete(URL + "/" + id)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SCHEDULE_EXCEPTION_NOT_FOUND"));
        save(body(day, "B", "7am", "15:00"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_SCHEDULE_TIME"));
    }

    private ResultActions save(String json) throws Exception {
        return mockMvc.perform(as("se-reception", post(URL)).contentType(MediaType.APPLICATION_JSON).content(json));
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
