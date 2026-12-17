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
import com.ocnilentes.mediagenda.modules.seller.domain.model.Seller;
import com.ocnilentes.mediagenda.modules.seller.domain.port.SellerRepository;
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
    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("America/Bogota"));
    private static final LocalDate SALE_DATE = TODAY.minusDays(4);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PanelUserRepository userRepository;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private SellerRepository sellerRepository;

    @BeforeEach
    void seedUsers() {
        saveIfMissing("lo-manager", PanelRole.ORDER_MANAGER);
        saveIfMissing("lo-receptionist", PanelRole.RECEPTIONIST);
        sellerRepository.save(new Seller("lo-seller-7", "Vendedor Siete", "LO-7", true));
    }

    @Test
    void registersSearchesAndDelivers() throws Exception {
        arrivals(order("T1-1", "Ana Pérez"), order("T1-2", "Luis Gómez"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.received").value(2))
                .andExpect(jsonPath("$.delivered").value(0))
                .andExpect(jsonPath("$.noticeStatus").value("DISABLED"))
                .andExpect(jsonPath("$.noticesAt").doesNotExist());

        String body = mockMvc.perform(get(BASE).param("from", TODAY.toString()).param("q", "perez").header("Authorization", bearer("lo-manager")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].orderNumber").value("T1-1"))
                .andExpect(jsonPath("$[0].status").value("READY"))
                .andExpect(jsonPath("$[0].profit").value(2000))
                .andExpect(jsonPath("$[0].arrivalDate").value(TODAY.toString()))
                .andExpect(jsonPath("$[0].deliveredAt").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$[0].id");

        // La casilla 4 no es de ningún vendedor: no se puede entregar.
        patchOrder(id, "{\"status\":\"DELIVERED\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UNKNOWN_SLOT"));

        patchOrder(id, "{\"storageSlot\":\"lo-7\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storageSlot").value("lo-7"));

        patchOrder(id, "{\"status\":\"DELIVERED\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"))
                .andExpect(jsonPath("$.deliveredAt").isNotEmpty());

        patchOrder(id, "{\"storageSlot\":\"8\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ORDER_LOCKED"));

        patchOrder(id, "{\"status\":\"READY\"}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));

        mockMvc.perform(get(BASE).param("from", TODAY.toString()).param("q", "T1-").param("status", "DELIVERED")
                        .header("Authorization", bearer("lo-manager")))
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void registersOrdersAlreadyDelivered() throws Exception {
        String delivered = order("T7-1", "Ana").replace("\"storageSlot\":\"4\"",
                "\"storageSlot\":\"lo-7\",\"status\":\"DELIVERED\"");
        arrivals(delivered)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.received").value(1))
                .andExpect(jsonPath("$.delivered").value(1))
                .andExpect(jsonPath("$.noticeStatus").value("NONE"))
                .andExpect(jsonPath("$.noticesAt").doesNotExist());

        mockMvc.perform(get(BASE).param("from", TODAY.toString()).param("q", "T7-1").header("Authorization", bearer("lo-manager")))
                .andExpect(jsonPath("$[0].status").value("DELIVERED"))
                .andExpect(jsonPath("$[0].deliveredAt").isNotEmpty());

        // Entregada sin casilla de un vendedor activo: se rechaza todo el lote.
        String unknownSlot = order("T7-3", "Luis").replace("\"storageSlot\":\"4\"", "\"status\":\"DELIVERED\"");
        arrivals(order("T7-2", "Ana"), unknownSlot)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("SLOT_REQUIRED"))
                .andExpect(jsonPath("$.details.index").value(1))
                .andExpect(jsonPath("$.details.orderNumber").value("T7-3"));
    }

    @Test
    void batchIsAllOrNothing() throws Exception {
        arrivals(order("T2-1", "Ana")).andExpect(status().isOk());

        arrivals(order("T2-2", "Luis"), order("T2-1", "Ana"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_ORDER_NUMBER"))
                .andExpect(jsonPath("$.details.index").value(1))
                .andExpect(jsonPath("$.details.orderNumber").value("T2-1"));

        mockMvc.perform(get(BASE).param("from", TODAY.toString()).param("q", "T2-2").header("Authorization", bearer("lo-manager")))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void patchRejectsOtherFields() throws Exception {
        arrivals(order("T3-1", "Ana")).andExpect(status().isOk());
        String body = mockMvc.perform(get(BASE).param("from", TODAY.toString()).param("q", "T3-1").header("Authorization", bearer("lo-manager")))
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

        mockMvc.perform(get(BASE).param("from", TODAY.toString()).header("Authorization", bearer("lo-receptionist")))
                .andExpect(status().isForbidden());
    }

    @Test
    void filtersBySaleDateWhenRequested() throws Exception {
        arrivals(order("T4-1", "Ana")).andExpect(status().isOk());

        mockMvc.perform(get(BASE).param("from", SALE_DATE.toString()).param("dateType", "SALE")
                        .param("q", "T4-1").header("Authorization", bearer("lo-manager")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].saleDate").value(SALE_DATE.toString()));

        // El mismo día de venta buscado como fecha de llegada no trae la orden (llegó hoy).
        mockMvc.perform(get(BASE).param("from", SALE_DATE.toString()).param("dateType", "ARRIVAL")
                        .param("q", "T4-1").header("Authorization", bearer("lo-manager")))
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void searchWithoutDateRangeIsRejected() throws Exception {
        mockMvc.perform(get("/api/v1/panel/orders").header("Authorization", bearer("lo-manager")))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void createsSingleOrder() throws Exception {
        mockMvc.perform(post(BASE)
                        .header("Authorization", bearer("lo-manager"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(order("t5-1", "Ana")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.orderNumber").value("T5-1"))
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.arrivalDate").value(TODAY.toString()))
                .andExpect(jsonPath("$.profit").value(2000));

        mockMvc.perform(post(BASE)
                        .header("Authorization", bearer("lo-manager"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(order("T5-1", "Ana")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_ORDER_NUMBER"));
    }

    @Test
    void createsOrderWithoutCost() throws Exception {
        mockMvc.perform(post(BASE)
                        .header("Authorization", bearer("lo-manager"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {"orderNumber":"T6-1","laboratory":"Lab X","saleDate":"%s","patientName":"Ana",
                                 "phone":"3001112233","lensType":"Monofocal","price":3000}
                                """, SALE_DATE)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.price").value(3000))
                .andExpect(jsonPath("$.cost").doesNotExist())
                .andExpect(jsonPath("$.profit").doesNotExist());
    }

    @Test
    void searchesAcrossAllDatesAndRejectsBadSort() throws Exception {
        arrivals(order("T9-1", "Zoraida Quintero")).andExpect(status().isOk());

        mockMvc.perform(get(BASE).param("q", "zoraida quintero").param("sort", "ARRIVAL_ASC")
                        .header("Authorization", bearer("lo-manager")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].orderNumber").value("T9-1"));

        mockMvc.perform(get(BASE).param("q", "zoraida").param("sort", "FOO")
                        .header("Authorization", bearer("lo-manager")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(get(BASE).param("q", "zo").header("Authorization", bearer("lo-manager")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("QUERY_TOO_SHORT"));
    }

    @Test
    void summaryCountsPendingOrders() throws Exception {
        arrivals(order("T8-1", "Ana")).andExpect(status().isOk());

        mockMvc.perform(get(BASE + "/summary").header("Authorization", bearer("lo-manager")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").isNumber())
                .andExpect(jsonPath("$.overdue").isNumber())
                .andExpect(jsonPath("$.overdueDays").value(7))
                .andExpect(jsonPath("$.oldestPendingArrival").isString());

        mockMvc.perform(get(BASE + "/summary").header("Authorization", bearer("lo-receptionist")))
                .andExpect(status().isForbidden());
    }

    @Test
    void emptyResultIsEmptyList() throws Exception {
        mockMvc.perform(get(BASE).param("from", TODAY.toString()).param("q", "no-such-order").header("Authorization", bearer("lo-manager")))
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
                {"orderNumber":"%s","laboratory":"Lab X","saleDate":"%s","patientName":"%s",
                 "phone":"3001112233","lensType":"Monofocal","cost":1000,"price":3000,"storageSlot":"4"}
                """, number, SALE_DATE, patient);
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
