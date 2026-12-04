package com.ocnilentes.mediagenda.modules.appointment.inbound.rest;

import com.ocnilentes.mediagenda.modules.appointment.application.ScheduleBlockService;
import com.ocnilentes.mediagenda.modules.appointment.domain.exception.ScheduleBlockConflictException;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Appointment;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleBlock;
import com.ocnilentes.mediagenda.shared.config.ScheduleAdminProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Bloqueos de agenda: días u horas que el bot no ofrece.
 * Protegido con X-Schedule-Admin-Token mientras no exista el login del panel.
 */
@RestController
@RequestMapping("/api/v1/internal/schedule-blocks")
public class ScheduleBlockAdminController {

    static final String TOKEN_HEADER = "X-Schedule-Admin-Token";
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final ScheduleBlockService scheduleBlockService;
    private final ScheduleAdminProperties properties;

    public ScheduleBlockAdminController(
            ScheduleBlockService scheduleBlockService,
            ScheduleAdminProperties properties
    ) {
        this.scheduleBlockService = scheduleBlockService;
        this.properties = properties;
    }

    public record CreateScheduleBlockRequest(
            LocalDate date,
            LocalDate endDate,
            LocalTime startTime,
            LocalTime endTime,
            String consultorio,
            String reason
    ) {
    }

    public record ScheduleBlockResponse(
            String id,
            LocalDate date,
            String startTime,
            String endTime,
            String consultorio,
            boolean fullDay,
            String reason,
            Instant createdAt
    ) {
        static ScheduleBlockResponse from(ScheduleBlock block) {
            return new ScheduleBlockResponse(
                    block.id(),
                    block.date(),
                    block.startTime() == null ? null : block.startTime().format(TIME_FORMAT),
                    block.endTime() == null ? null : block.endTime().format(TIME_FORMAT),
                    block.consultorio() == null ? "AMBOS" : block.consultorio().name(),
                    block.isFullDay(),
                    block.reason(),
                    block.createdAt()
            );
        }
    }

    public record ConflictingAppointment(
            String id,
            LocalDate date,
            String time,
            String consultorio,
            String patientName
    ) {
        static ConflictingAppointment from(Appointment appointment) {
            return new ConflictingAppointment(
                    appointment.id(),
                    appointment.date(),
                    appointment.time().format(TIME_FORMAT),
                    appointment.consultorio().name(),
                    appointment.patientName()
            );
        }
    }

    public record ConflictResponse(
            String code,
            String message,
            List<ConflictingAppointment> conflicts
    ) {
    }

    @PostMapping
    public ResponseEntity<List<ScheduleBlockResponse>> create(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestBody(required = false) CreateScheduleBlockRequest request
    ) {
        requireValidToken(token);
        if (request == null) {
            throw new IllegalArgumentException("El cuerpo de la solicitud es obligatorio");
        }
        List<ScheduleBlock> created = scheduleBlockService.create(new ScheduleBlockService.CreateCommand(
                request.date(),
                request.endDate(),
                request.startTime(),
                request.endTime(),
                parseConsultorio(request.consultorio()),
                request.reason()
        ));
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(created.stream().map(ScheduleBlockResponse::from).toList());
    }

    @GetMapping
    public List<ScheduleBlockResponse> list(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to
    ) {
        requireValidToken(token);
        return scheduleBlockService.list(from, to).stream().map(ScheduleBlockResponse::from).toList();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(
            @RequestHeader(value = TOKEN_HEADER, required = false) String token,
            @PathVariable String id
    ) {
        requireValidToken(token);
        if (!scheduleBlockService.delete(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Bloqueo no encontrado");
        }
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(ScheduleBlockConflictException.class)
    ResponseEntity<ConflictResponse> handleConflict(ScheduleBlockConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ConflictResponse(
                "SCHEDULE_BLOCK_CONFLICT",
                exception.getMessage(),
                exception.conflicts().stream().map(ConflictingAppointment::from).toList()
        ));
    }

    /**
     * JSON ilegible o fechas/horas mal escritas (ej. "2026-13-01", "8am") son error del
     * cliente, no 500. También cubre texto que no llega en UTF-8 (pasa con tildes al usar
     * curl desde Git Bash en Windows).
     */
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ConflictResponse> handleMalformed(Exception exception) {
        return ResponseEntity.badRequest().body(new ConflictResponse(
                "BAD_REQUEST",
                "Solicitud ilegible. Revisa que el JSON sea válido y esté en UTF-8, "
                        + "con fechas yyyy-MM-dd y horas HH:mm.",
                List.of()
        ));
    }

    private static Consultorio parseConsultorio(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if ("AMBOS".equals(normalized)) {
            return null;
        }
        try {
            return Consultorio.valueOf(normalized);
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("consultorio debe ser A, B o AMBOS");
        }
    }

    private void requireValidToken(String providedToken) {
        if (!StringUtils.hasText(properties.token())) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Schedule admin token is not configured"
            );
        }
        byte[] expected = properties.token().getBytes(StandardCharsets.UTF_8);
        byte[] provided = providedToken == null
                ? new byte[0]
                : providedToken.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, provided)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
    }
}
