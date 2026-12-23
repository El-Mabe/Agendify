package com.ocnilentes.mediagenda.modules.appointment.inbound.rest;

import com.ocnilentes.mediagenda.modules.appointment.application.PanelAppointmentService;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.AppointmentOrigin;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.AttendanceStatus;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.PanelAppointment;
import com.ocnilentes.mediagenda.modules.auth.application.AuthService;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import com.ocnilentes.mediagenda.shared.exception.PanelApi;
import com.ocnilentes.mediagenda.shared.security.SecurityConfig;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@PanelApi
@RestController
@RequestMapping("/api/v1/panel/appointments")
public class PanelAppointmentController {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final PanelAppointmentService service;
    private final AuthService authService;

    public PanelAppointmentController(PanelAppointmentService service, AuthService authService) {
        this.service = service;
        this.authService = authService;
    }

    @GetMapping
    public List<AppointmentResponse> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Consultorio office
    ) {
        Consultorio effectiveOffice = isDoctor(jwt)
                ? authService.currentUser(jwt.getSubject()).consultorio()
                : office;
        return service.list(from, to, effectiveOffice).stream()
                .map(AppointmentResponse::from)
                .toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AppointmentResponse create(@RequestBody CreateAppointmentRequest request) {
        PanelAppointment created = service.create(new PanelAppointmentService.CreateCommand(
                request.date(),
                parseTime(request.time()),
                request.office(),
                request.patientName(),
                request.documentNumber(),
                request.phone(),
                request.notes(),
                request.attendance(),
                Boolean.TRUE.equals(request.additional())
        ));
        return AppointmentResponse.from(created);
    }

    @PatchMapping("/{id}")
    public AppointmentResponse update(@PathVariable String id, @RequestBody UpdateAppointmentRequest request) {
        PanelAppointment updated = service.update(id, new PanelAppointmentService.UpdateCommand(
                request.patientName(),
                request.documentNumber(),
                request.phone(),
                request.notes(),
                request.attendance()
        ));
        return AppointmentResponse.from(updated);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable String id) {
        service.cancel(id);
    }

    private static boolean isDoctor(Jwt jwt) {
        return PanelRole.DOCTOR.name().equals(jwt.getClaimAsString(SecurityConfig.ROLE_CLAIM));
    }

    private static LocalTime parseTime(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalTime.parse(value.trim(), TIME_FORMAT);
        } catch (DateTimeParseException exception) {
            throw ApiException.unprocessable("INVALID_TIME", "Time must use the HH:mm format.");
        }
    }

    public record CreateAppointmentRequest(
            LocalDate date,
            String time,
            Consultorio office,
            String patientName,
            String documentNumber,
            String phone,
            String notes,
            String attendance,
            Boolean additional
    ) {
    }

    public record UpdateAppointmentRequest(
            String patientName,
            String documentNumber,
            String phone,
            String notes,
            String attendance
    ) {
    }

    public record AppointmentResponse(
            String id,
            LocalDate date,
            String time,
            Consultorio office,
            String patientName,
            String documentNumber,
            String phone,
            String notes,
            AttendanceStatus attendance,
            AppointmentOrigin origin,
            boolean additional
    ) {
        static AppointmentResponse from(PanelAppointment panelAppointment) {
            Appointment appointment = panelAppointment.appointment();
            return new AppointmentResponse(
                    appointment.id(),
                    appointment.date(),
                    appointment.time().format(TIME_FORMAT),
                    appointment.consultorio(),
                    appointment.patientName(),
                    appointment.cedula(),
                    appointment.phone(),
                    panelAppointment.notes(),
                    AttendanceStatus.parse(appointment.asistencia()).orElse(null),
                    panelAppointment.origin(),
                    appointment.additional()
            );
        }
    }
}
