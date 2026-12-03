package com.ocnilentes.mediagenda.modules.order.inbound.rest;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ocnilentes.mediagenda.bootstrap.MediAgendaApplication;
import com.ocnilentes.mediagenda.modules.auth.application.TokenService;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

// El límite en los tests es de 3 peticiones por minuto; cada test usa su propia IP.
@SpringBootTest(classes = MediAgendaApplication.class)
@AutoConfigureMockMvc
class PublicOrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PanelUserRepository userRepository;

    @Autowired
    private TokenService tokenService;

    @Test
    void returnsOnlyTheStatusWithoutLogin() throws Exception {
        registerOrder("PUB-1");

        lookup("pub-1", "198.51.100.1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", aMapWithSize(1)))
                .andExpect(jsonPath("$.status").value("READY"));
    }

    @Test
    void unknownNumberGetsGenericAnswer() throws Exception {
        lookup("NOPE-404", "198.51.100.2")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value((Object) null))
                .andExpect(jsonPath("$.message").value(PublicOrderController.NOT_AVAILABLE_MESSAGE));
    }

    @Test
    void ignoresStaleTokenOnPublicRoute() throws Exception {
        mockMvc.perform(get("/api/v1/public/orders/X-1")
                        .header("X-Forwarded-For", "198.51.100.3")
                        .header("Authorization", "Bearer expired-token"))
                .andExpect(status().isOk());
    }

    @Test
    void limitsRequestsPerClientIp() throws Exception {
        for (int i = 0; i < 3; i++) {
            lookup("X-" + i, "198.51.100.4").andExpect(status().isOk());
        }

        lookup("X-9", "198.51.100.4")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));

        lookup("X-9", "198.51.100.5").andExpect(status().isOk());
    }

    private ResultActions lookup(String number, String ip) throws Exception {
        return mockMvc.perform(get("/api/v1/public/orders/" + number).header("X-Forwarded-For", ip));
    }

    private void registerOrder(String number) throws Exception {
        if (userRepository.findById("pub-manager").isEmpty()) {
            userRepository.save(new PanelUser("pub-manager", "pub-manager", "hash", "Manager",
                    PanelRole.ORDER_MANAGER, null, true));
        }
        String token = tokenService.issue(userRepository.findById("pub-manager").orElseThrow());
        LocalDate saleDate = LocalDate.now(ZoneId.of("America/Bogota")).minusDays(2);
        mockMvc.perform(post("/api/v1/panel/orders/arrivals")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {"orders":[{"orderNumber":"%s","laboratory":"Lab X","saleDate":"%s",
                                  "patientName":"Ana","phone":"3001112233","lensType":"Monofocal",
                                  "cost":1000,"price":3000,"storageSlot":"4"}]}
                                """, number, saleDate)))
                .andExpect(status().isOk());
    }
}
