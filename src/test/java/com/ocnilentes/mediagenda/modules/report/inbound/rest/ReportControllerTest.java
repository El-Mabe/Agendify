package com.ocnilentes.mediagenda.modules.report.inbound.rest;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
import com.ocnilentes.mediagenda.modules.report.application.PayWeek;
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

@SpringBootTest(classes = MediAgendaApplication.class)
@AutoConfigureMockMvc
class ReportControllerTest {

    private static final String SELLERS = "/api/v1/panel/sellers";
    private static final String COMMISSIONS = "/api/v1/panel/reports/commissions";
    private static final String ATTENDANCE = "/api/v1/panel/reports/attendance";
    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("America/Bogota"));
    // Filtro JsonPath de la fila del vendedor de esta prueba (la base H2 se comparte con otras clases).
    private static final String ROW = "$.sellers[?(@.storageSlot == 'RC-1')]";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PanelUserRepository userRepository;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private AppointmentRepository appointmentRepository;

    @BeforeEach
    void seedUsers() {
        saveIfMissing("rc-admin", PanelRole.ADMIN);
        saveIfMissing("rc-manager", PanelRole.ORDER_MANAGER);
        saveIfMissing("rc-doctor", PanelRole.DOCTOR);
    }

    @Test
    void deliveredOrdersEarnCommissionForTheSlotOwner() throws Exception {
        String seller = mockMvc.perform(post(SELLERS).header("Authorization", bearer("rc-admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Reporte Uno\",\"storageSlot\":\"RC-1\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.active").value(true))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(post(SELLERS).header("Authorization", bearer("rc-admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Otro\",\"storageSlot\":\"rc-1\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SELLER_SLOT_TAKEN"));

        deliver("RC-A", 100_000);
        deliver("RC-B", 50_000);
        // Lista pero no entregada: no cuenta.
        arrival("RC-C", 70_000);

        PayWeek week = PayWeek.containing(TODAY);
        mockMvc.perform(get(COMMISSIONS).header("Authorization", bearer("rc-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.weekStart").value(week.start().toString()))
                .andExpect(jsonPath("$.weekEnd").value(week.end().toString()))
                .andExpect(jsonPath("$.rate").value(3))
                .andExpect(jsonPath(ROW + ".name", contains("Reporte Uno")))
                .andExpect(jsonPath(ROW + ".sellerId", contains((String) JsonPath.read(seller, "$.id"))))
                .andExpect(jsonPath(ROW + ".orders", contains(2)))
                .andExpect(jsonPath(ROW + ".sales", contains(150_000)))
                .andExpect(jsonPath(ROW + ".commission", contains(4_500)));

        mockMvc.perform(get(COMMISSIONS).param("weekOf", TODAY.toString()).param("rate", "5")
                        .header("Authorization", bearer("rc-admin")))
                .andExpect(jsonPath("$.rate").value(5))
                .andExpect(jsonPath(ROW + ".commission", contains(7_500)));

        // La semana anterior no tiene estas entregas.
        mockMvc.perform(get(COMMISSIONS).param("weekOf", TODAY.minusDays(7).toString())
                        .header("Authorization", bearer("rc-admin")))
                .andExpect(jsonPath(ROW).isEmpty());
    }

    @Test
    void invalidRateIsRejected() throws Exception {
        mockMvc.perform(get(COMMISSIONS).param("rate", "0").header("Authorization", bearer("rc-admin")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVALID_RATE"));
    }

    @Test
    void attendanceCountsOnlyWhoAttended() throws Exception {
        // Domingo de hace años, para no mezclarse con las citas de otras pruebas.
        LocalDate day = LocalDate.of(2019, 3, 3);
        appointmentRepository.save(new Appointment("rc-yes", day, LocalTime.of(8, 0), Consultorio.A, "Ana Perez",
                "1000000091", "573001112233", "ASISTIO", null, true));
        appointmentRepository.save(new Appointment("rc-no", day, LocalTime.of(8, 20), Consultorio.A, "Luis Gomez",
                "1000000092", "573001112234", "NO ASISTIO", null));
        Appointment cancelled = appointmentRepository.save(new Appointment("rc-cancelled", day, LocalTime.of(8, 40),
                Consultorio.A, "Sofia Ruiz", "1000000093", "573001112235", null, null));
        appointmentRepository.delete(cancelled);

        mockMvc.perform(get(ATTENDANCE).param("period", "DAY").param("date", day.toString())
                        .header("Authorization", bearer("rc-admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totals.attended").value(1))
                .andExpect(jsonPath("$.totals.additional").value(1))
                .andExpect(jsonPath("$.totals.whatsapp").value(1))
                .andExpect(jsonPath("$.totals.absent").value(1))
                .andExpect(jsonPath("$.totals.cancelled").value(1))
                .andExpect(jsonPath("$.patients.length()").value(1))
                .andExpect(jsonPath("$.patients[0].time").value("08:00"))
                .andExpect(jsonPath("$.patients[0].documentNumber").value("1000000091"));
        mockMvc.perform(get(ATTENDANCE).param("period", "YEAR").param("date", day.toString())
                        .header("Authorization", bearer("rc-admin")))
                .andExpect(jsonPath("$.from").value("2019-01-01"))
                .andExpect(jsonPath("$.buckets[2].from").value("2019-03-01"))
                .andExpect(jsonPath("$.buckets[2].totals.attended").value(1))
                .andExpect(jsonPath("$.hours[0].hour").value(8))
                .andExpect(jsonPath("$.hours[0].attended").value(1))
                .andExpect(jsonPath("$.patients").isEmpty());

        mockMvc.perform(get(ATTENDANCE).param("period", "DECADE").header("Authorization", bearer("rc-admin")))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(get(ATTENDANCE).header("Authorization", bearer("rc-doctor")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ATTENDANCE)).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyAdminsSeeReportsAndEditSellers() throws Exception {
        mockMvc.perform(get(COMMISSIONS).header("Authorization", bearer("rc-manager")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(COMMISSIONS).header("Authorization", bearer("rc-doctor")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(COMMISSIONS))
                .andExpect(status().isUnauthorized());

        // Quien gestiona órdenes ve los vendedores (para elegir la casilla), pero no los edita.
        mockMvc.perform(get(SELLERS).header("Authorization", bearer("rc-manager")))
                .andExpect(status().isOk());
        mockMvc.perform(post(SELLERS).header("Authorization", bearer("rc-manager"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"X\",\"storageSlot\":\"RC-X\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(SELLERS).header("Authorization", bearer("rc-doctor")))
                .andExpect(status().isForbidden());
    }

    private void deliver(String number, long price) throws Exception {
        String id = arrival(number, price);
        mockMvc.perform(patch("/api/v1/panel/orders/" + id).header("Authorization", bearer("rc-admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isOk());
    }

    private String arrival(String number, long price) throws Exception {
        ResultActions created = mockMvc.perform(post("/api/v1/panel/orders").header("Authorization", bearer("rc-admin"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {"orderNumber":"%s","laboratory":"Lab X","saleDate":"%s","patientName":"Ana",
                                 "phone":"3001112233","lensType":"Monofocal","cost":1000,"price":%d,"storageSlot":"RC-1"}
                                """, number, TODAY.minusDays(3), price)))
                .andExpect(status().isCreated());
        return JsonPath.read(created.andReturn().getResponse().getContentAsString(), "$.id");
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
