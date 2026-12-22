package com.ocnilentes.mediagenda.modules.appointment.inbound.rest;

import com.ocnilentes.mediagenda.modules.appointment.application.ScheduleExceptionService;
import com.ocnilentes.mediagenda.modules.appointment.domain.exception.ScheduleExceptionConflictException;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleException;
import com.ocnilentes.mediagenda.modules.auth.application.AuthService;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelRole;
import com.ocnilentes.mediagenda.modules.auth.domain.model.PanelUser;
import com.ocnilentes.mediagenda.modules.auth.domain.port.PanelUserRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import com.ocnilentes.mediagenda.shared.exception.PanelApi;
import com.ocnilentes.mediagenda.shared.security.SecurityConfig;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Horarios especiales por fecha, con el login del panel. Roles en {@link SecurityConfig}: ver =
 * SUPER_ADMIN, ADMIN, RECEPTIONIST y DOCTOR (solo su consultorio); guardar y quitar = los tres primeros.
 */
@PanelApi
@RestController
@RequestMapping("/api/v1/panel/schedule-exceptions")
public class PanelScheduleExceptionController {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final ScheduleExceptionService service;
    private final AuthService authService;
    private final PanelUserRepository userRepository;

    public PanelScheduleExceptionController(
            ScheduleExceptionService service,
            AuthService authService,
            PanelUserRepository userRepository
    ) {
        this.service = service;
        this.authService = authService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public List<ScheduleExceptionResponse> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        List<ScheduleException> exceptions = service.list(from, to);
        if (PanelRole.DOCTOR.name().equals(jwt.getClaimAsString(SecurityConfig.ROLE_CLAIM))) {
            Consultorio own = authService.currentUser(jwt.getSubject()).consultorio();
            exceptions = exceptions.stream().filter(exception -> exception.consultorio() == own).toList();
        }
        return toResponses(exceptions);
    }

    /** Crea o reemplaza el horario especial de cada día del rango. */
    @PostMapping
    public List<ScheduleExceptionResponse> save(
            @AuthenticationPrincipal Jwt jwt,
            @RequestBody SaveScheduleExceptionRequest request
    ) {
        try {
            return toResponses(service.save(new ScheduleExceptionService.SaveCommand(
                    request.date(),
                    request.endDate(),
                    request.office(),
                    parseTime(request.startTime(), "INVALID_SCHEDULE_TIME"),
                    parseTime(request.endTime(), "INVALID_SCHEDULE_TIME"),
                    parseTime(request.lunchStart(), "INVALID_LUNCH_TIME"),
                    parseTime(request.lunchEnd(), "INVALID_LUNCH_TIME"),
                    request.reason(),
                    jwt.getSubject()
            )));
        } catch (ScheduleExceptionConflictException exception) {
            throw conflict(exception);
        }
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        try {
            if (!service.delete(id)) {
                throw ApiException.notFound("SCHEDULE_EXCEPTION_NOT_FOUND", "Schedule exception not found.");
            }
        } catch (ScheduleExceptionConflictException exception) {
            throw conflict(exception);
        }
    }

    private List<ScheduleExceptionResponse> toResponses(List<ScheduleException> exceptions) {
        Map<String, String> names = new HashMap<>();
        return exceptions.stream()
                .map(exception -> ScheduleExceptionResponse.from(exception, exception.updatedBy() == null
                        ? null
                        : names.computeIfAbsent(exception.updatedBy(), this::displayName)))
                .toList();
    }

    private String displayName(String userId) {
        return userRepository.findById(userId).map(PanelUser::displayName).orElse(null);
    }

    private static LocalTime parseTime(String value, String errorCode) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalTime.parse(value.trim(), TIME_FORMAT);
        } catch (DateTimeParseException exception) {
            throw ApiException.unprocessable(errorCode, "Times must use the HH:mm format.");
        }
    }

    private static ApiException conflict(ScheduleExceptionConflictException exception) {
        return ApiException.conflict(
                "SCHEDULE_EXCEPTION_CONFLICT",
                "There are appointments outside those hours. Move or cancel them first."
        ).withDetails(Map.of(
                "conflicts",
                exception.conflicts().stream().map(PanelScheduleExceptionController::conflictItem).toList()
        ));
    }

    private static Map<String, Object> conflictItem(Appointment appointment) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", appointment.id());
        item.put("date", appointment.date().toString());
        item.put("time", appointment.time().format(TIME_FORMAT));
        item.put("office", appointment.consultorio().name());
        item.put("patientName", appointment.patientName());
        return item;
    }

    /** `office` null = both offices. `endTime` is exclusive. `lunchStart`/`lunchEnd` null = no lunch. */
    public record SaveScheduleExceptionRequest(
            LocalDate date,
            LocalDate endDate,
            Consultorio office,
            String startTime,
            String endTime,
            String lunchStart,
            String lunchEnd,
            String reason
    ) {
    }

    public record ScheduleExceptionResponse(
            String id,
            LocalDate date,
            Consultorio office,
            String startTime,
            String endTime,
            String lunchStart,
            String lunchEnd,
            String reason,
            Instant updatedAt,
            String updatedBy
    ) {
        static ScheduleExceptionResponse from(ScheduleException exception, String updatedByName) {
            return new ScheduleExceptionResponse(
                    exception.id(),
                    exception.date(),
                    exception.consultorio(),
                    exception.startTime().format(TIME_FORMAT),
                    exception.endTime().format(TIME_FORMAT),
                    exception.lunchStart() == null ? null : exception.lunchStart().format(TIME_FORMAT),
                    exception.lunchEnd() == null ? null : exception.lunchEnd().format(TIME_FORMAT),
                    exception.reason(),
                    exception.updatedAt(),
                    updatedByName
            );
        }
    }
}
