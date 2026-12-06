package com.ocnilentes.mediagenda.modules.appointment.inbound.rest;

import com.ocnilentes.mediagenda.modules.appointment.application.ScheduleBlockService;
import com.ocnilentes.mediagenda.modules.appointment.domain.exception.ScheduleBlockConflictException;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleBlock;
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
 * Bloqueos de agenda (días u horas que no se pueden agendar), con el login del panel.
 * Roles en {@link SecurityConfig}: ver = SUPER_ADMIN, ADMIN, RECEPTIONIST y DOCTOR (solo su
 * consultorio y los de ambos); crear y quitar = SUPER_ADMIN, ADMIN y RECEPTIONIST.
 */
@PanelApi
@RestController
@RequestMapping("/api/v1/panel/schedule-blocks")
public class PanelScheduleBlockController {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final ScheduleBlockService service;
    private final AuthService authService;
    private final PanelUserRepository userRepository;

    public PanelScheduleBlockController(
            ScheduleBlockService service,
            AuthService authService,
            PanelUserRepository userRepository
    ) {
        this.service = service;
        this.authService = authService;
        this.userRepository = userRepository;
    }

    @GetMapping
    public List<ScheduleBlockResponse> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        List<ScheduleBlock> blocks = service.list(from, to);
        if (isDoctor(jwt)) {
            Consultorio own = authService.currentUser(jwt.getSubject()).consultorio();
            blocks = blocks.stream().filter(block -> block.consultorio() == null || block.consultorio() == own).toList();
        }
        return toResponses(blocks);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public List<ScheduleBlockResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @RequestBody CreateScheduleBlockRequest request
    ) {
        if (request == null) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "The request body is required.");
        }
        try {
            List<ScheduleBlock> created = service.create(new ScheduleBlockService.CreateCommand(
                    request.date(),
                    request.endDate(),
                    parseTime(request.startTime()),
                    parseTime(request.endTime()),
                    request.office(),
                    request.reason(),
                    jwt.getSubject()
            ));
            return toResponses(created);
        } catch (ScheduleBlockConflictException exception) {
            throw ApiException.conflict(
                    "SCHEDULE_BLOCK_CONFLICT",
                    "There are appointments inside the block. Move or cancel them first."
            ).withDetails(Map.of("conflicts", exception.conflicts().stream().map(PanelScheduleBlockController::conflict).toList()));
        }
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        if (!service.delete(id)) {
            throw ApiException.notFound("SCHEDULE_BLOCK_NOT_FOUND", "Schedule block not found.");
        }
    }

    private List<ScheduleBlockResponse> toResponses(List<ScheduleBlock> blocks) {
        Map<String, String> names = new HashMap<>();
        return blocks.stream()
                .map(block -> ScheduleBlockResponse.from(block, block.createdBy() == null
                        ? null
                        : names.computeIfAbsent(block.createdBy(), this::displayName)))
                .toList();
    }

    private String displayName(String userId) {
        return userRepository.findById(userId).map(PanelUser::displayName).orElse(null);
    }

    private static boolean isDoctor(Jwt jwt) {
        return PanelRole.DOCTOR.name().equals(jwt.getClaimAsString(SecurityConfig.ROLE_CLAIM));
    }

    private static LocalTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalTime.parse(value.trim(), TIME_FORMAT);
        } catch (DateTimeParseException exception) {
            throw ApiException.unprocessable("INVALID_BLOCK_TIME", "Times must use the HH:mm format.");
        }
    }

    private static Map<String, Object> conflict(Appointment appointment) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", appointment.id());
        item.put("date", appointment.date().toString());
        item.put("time", appointment.time().format(TIME_FORMAT));
        item.put("office", appointment.consultorio().name());
        item.put("patientName", appointment.patientName());
        return item;
    }

    /** `office` null = both offices. `startTime`/`endTime` null = full day; `endTime` is exclusive. */
    public record CreateScheduleBlockRequest(
            LocalDate date,
            LocalDate endDate,
            String startTime,
            String endTime,
            Consultorio office,
            String reason
    ) {
    }

    public record ScheduleBlockResponse(
            String id,
            LocalDate date,
            String startTime,
            String endTime,
            Consultorio office,
            boolean fullDay,
            String reason,
            Instant createdAt,
            String createdBy
    ) {
        static ScheduleBlockResponse from(ScheduleBlock block, String createdByName) {
            return new ScheduleBlockResponse(
                    block.id(),
                    block.date(),
                    block.startTime() == null ? null : block.startTime().format(TIME_FORMAT),
                    block.endTime() == null ? null : block.endTime().format(TIME_FORMAT),
                    block.consultorio(),
                    block.isFullDay(),
                    block.reason(),
                    block.createdAt(),
                    createdByName
            );
        }
    }
}
