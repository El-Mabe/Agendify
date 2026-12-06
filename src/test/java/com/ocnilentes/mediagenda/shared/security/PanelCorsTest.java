package com.ocnilentes.mediagenda.shared.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ocnilentes.mediagenda.bootstrap.MediAgendaApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/** The web panel on GitHub Pages calls the API from https://ocnilentes.github.io. */
@SpringBootTest(classes = MediAgendaApplication.class)
@AutoConfigureMockMvc
class PanelCorsTest {

    private static final String PAGES = "https://ocnilentes.github.io";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void preflightFromThePanelIsAllowedWithoutToken() throws Exception {
        mockMvc.perform(options("/api/v1/panel/users")
                        .header("Origin", PAGES)
                        .header("Access-Control-Request-Method", "PATCH")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", PAGES))
                .andExpect(header().string("Access-Control-Allow-Methods", org.hamcrest.Matchers.containsString("PATCH")))
                .andExpect(header().string("Access-Control-Allow-Headers", org.hamcrest.Matchers.containsStringIgnoringCase("authorization")));
    }

    @Test
    void errorResponsesStillCarryTheCorsHeader() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me").header("Origin", PAGES))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_INVALID"))
                .andExpect(header().string("Access-Control-Allow-Origin", PAGES))
                .andExpect(header().string("Access-Control-Expose-Headers", org.hamcrest.Matchers.containsString("Retry-After")));
    }

    @Test
    void otherOriginsAreRejected() throws Exception {
        mockMvc.perform(options("/api/v1/auth/login")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
