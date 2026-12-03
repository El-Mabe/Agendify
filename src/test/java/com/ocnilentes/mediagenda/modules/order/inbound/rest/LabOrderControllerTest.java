package com.ocnilentes.mediagenda.modules.order.inbound.rest;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.ocnilentes.mediagenda.bootstrap.MediAgendaApplication;
import com.ocnilentes.mediagenda.modules.auth.application.TokenService;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import java.time.LocalDate;
import java.time.ZoneId;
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
class LabOrderControllerTest {

    private static final String BASE = "/api/v1/panel/orders";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PanelUserRepository userRepository;

    @Autowired
    private TokenService tokenService;

    @BeforeEach
    void seedUsers() {
        saveIfMissing("lo-manager", PanelRole.ORDER_MANAGER);
        saveIfMissing("lo-receptionist", PanelRole.RECEPTIONIST);
    }

    @Test
    void registersSearchesAndDelivers() throws Exception {
        arrivals(order("T1-1", "Ana Pérez"), order("T1-2", "Luis Gómez"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.received").value(2));

        String body = mockMvc.perform(get(BASE).param("q", "perez").header("Authorization", bearer("lo-manager")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].orderNumber").value("T1-1"))
                .andExpect(jsonPath("$[0].status").value("READY"))
                .andExpect(jsonPath("$[0].profit").value(2000))
                .andExpect(jsonPath("$[0].arrivalDate").value(LocalDate.now(ZoneId.of("America/Bogota")).toString()))
                .andExpect(jsonPath("$[0].deliveredAt").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$[0].id");

        patchOrder(id, "{\"storageSlot\":\"7\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storageSlot").value("7"));

        patchOrder(id, "{\"status\":\"DELIVERED\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.deliveredAt").isNotEmpty());

        patchOrder(id, "{\"status\":\"READY\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));

        mockMvc.perform(get(BASE).param("q", "T1-").param("status", "DELIVERED")
                        .header("Authorization", bearer("lo-manager")))
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void batchIsAllOrNothing() throws Exception {
        arrivals(order("T2-1", "Ana")).andExpect(status().isOk());

        arrivals(order("T2-2", "Luis"), order("T2-1", "Ana"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_ORDER_NUMBER"))
                .andExpect(jsonPath("$.details.index").value(1))
                .andExpect(jsonPath("$.details.orderNumber").value("T2-1"));

        mockMvc.perform(get(BASE).param("q", "T2-2").header("Authorization", bearer("lo-manager")))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void patchRejectsOtherFields() throws Exception {
        arrivals(order("T3-1", "Ana")).andExpect(status().isOk());
        String body = mockMvc.perform(get(BASE).param("q", "T3-1").header("Authorization", bearer("lo-manager")))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$[0].id");

        patchOrder(id, "{\"price\":1}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("FIELD_NOT_EDITABLE"))
                .andExpect(jsonPath("$.details.field").value("price"));
    }

    @Test
    void unknownOrderIsNotFoundAndWrongRoleIsForbidden() throws Exception {
        patchOrder("missing", "{\"status\":\"DELIVERED\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));

        mockMvc.perform(get(BASE).header("Authorization", bearer("lo-receptionist")))
                .andExpect(status().isForbidden());
    }

    @Test
    void emptyResultIsEmptyList() throws Exception {
        mockMvc.perform(get(BASE).param("q", "no-such-order").header("Authorization", bearer("lo-manager")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    private ResultActions arrivals(String... orders) throws Exception {
        return mockMvc.perform(post(BASE + "/arrivals")
                .header("Authorization", bearer("lo-manager"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"orders\":[" + String.join(",", orders) + "]}"));
    }

    private ResultActions patchOrder(String id, String json) throws Exception {
        return mockMvc.perform(patch(BASE + "/" + id)
                .header("Authorization", bearer("lo-manager"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private static String order(String number, String patient) {
        return String.format("""
                {"orderNumber":"%s","laboratory":"Lab X","saleDate":"2026-11-28","patientName":"%s",
                 "phone":"3001112233","lensType":"Monofocal","cost":1000,"price":3000,"storageSlot":"4"}
                """, number, patient);
    }

    private String bearer(String userId) {
        return "Bearer " + tokenService.issue(userRepository.findById(userId).orElseThrow());
    }

    private void saveIfMissing(String id, PanelRole role) {
        if (userRepository.findById(id).isEmpty()) {
            userRepository.save(new PanelUser(id, id, "hash", "User " + id, role, null, true));
        }
    }
}
