package com.ocnilentes.mediagenda.modules.appointment.inbound.rest;

import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ocnilentes.mediagenda.modules.appointment.application.ScheduleBlockService;
import com.ocnilentes.mediagenda.modules.appointment.domain.exception.ScheduleBlockConflictException;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleBlock;
import com.ocnilentes.mediagenda.shared.config.ScheduleAdminProperties;
import com.ocnilentes.mediagenda.shared.exception.GlobalExceptionHandler;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ScheduleBlockAdminControllerTest {

    private static final String TOKEN = "secret-token";
    private static final String URL = "/api/v1/internal/schedule-blocks";
    private static final LocalDate DAY = LocalDate.of(2026, 12, 2);

    private ScheduleBlockService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(ScheduleBlockService.class);
        mvc = buildMvc(TOKEN);
    }

    private MockMvc buildMvc(String configuredToken) {
        return MockMvcBuilders
                .standaloneSetup(new ScheduleBlockAdminController(service, new ScheduleAdminProperties(configuredToken)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void returns503WhenTokenIsNotConfigured() throws Exception {
        buildMvc("").perform(get(URL).header(ScheduleBlockAdminController.TOKEN_HEADER, "anything"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void returns401WithWrongOrMissingToken() throws Exception {
        mvc.perform(get(URL).header(ScheduleBlockAdminController.TOKEN_HEADER, "wrong"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        verify(service, never()).list(any(), any());
    }

    @Test
    void createsBlockAndReturns201() throws Exception {
        when(service.create(any())).thenReturn(List.of(new ScheduleBlock(
                "b1", DAY, LocalTime.of(10, 0), LocalTime.of(11, 0), Consultorio.B, "Reunión", Instant.now()
        )));

        mvc.perform(post(URL)
                        .header(ScheduleBlockAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"date":"2026-12-02","startTime":"10:00","endTime":"11:00",
                                 "consultorio":"b","reason":"Reunión"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value("b1"))
                .andExpect(jsonPath("$[0].startTime").value("10:00"))
                .andExpect(jsonPath("$[0].consultorio").value("B"))
                .andExpect(jsonPath("$[0].fullDay").value(false));

        ArgumentCaptor<ScheduleBlockService.CreateCommand> captor =
                ArgumentCaptor.forClass(ScheduleBlockService.CreateCommand.class);
        verify(service).create(captor.capture());
        org.junit.jupiter.api.Assertions.assertEquals(Consultorio.B, captor.getValue().consultorio());
    }

    @Test
    void returns409WithConflictingAppointments() throws Exception {
        when(service.create(any())).thenThrow(new ScheduleBlockConflictException(List.of(new Appointment(
                "apt-1", DAY, LocalTime.of(10, 0), Consultorio.A, "Ana Pérez", "1001", "573001", null, null
        ))));

        mvc.perform(post(URL)
                        .header(ScheduleBlockAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-12-02\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCHEDULE_BLOCK_CONFLICT"))
                .andExpect(jsonPath("$.conflicts[0].id").value("apt-1"))
                .andExpect(jsonPath("$.conflicts[0].time").value("10:00"));
    }

    @Test
    void returns400ForValidationErrorsAndMalformedInput() throws Exception {
        when(service.create(any())).thenThrow(new IllegalArgumentException("No se pueden bloquear fechas pasadas"));
        mvc.perform(post(URL)
                        .header(ScheduleBlockAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2020-01-01\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post(URL)
                        .header(ScheduleBlockAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-12-02\",\"consultorio\":\"C\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post(URL)
                        .header(ScheduleBlockAdminController.TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-13-45\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deleteReturns204Or404() throws Exception {
        when(service.delete("b1")).thenReturn(true);
        mvc.perform(delete(URL + "/b1").header(ScheduleBlockAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isNoContent());

        mvc.perform(delete(URL + "/missing").header(ScheduleBlockAdminController.TOKEN_HEADER, TOKEN))
                .andExpect(status().isNotFound());
    }
}
