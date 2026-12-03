package com.ocnilentes.mediagenda.shared.exception;

import com.ocnilentes.mediagenda.shared.response.PanelErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(annotations = PanelApi.class)
public class PanelApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(PanelApiExceptionHandler.class);
    private static final String VALIDATION_ERROR = "VALIDATION_ERROR";
    private static final String INVALID_REQUEST_MESSAGE = "The request data is not valid.";

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<PanelErrorResponse> handleApi(ApiException exception, HttpServletRequest request) {
        return build(exception.getStatus(), exception.getCode(), exception.getMessage(), exception.getDetails(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<PanelErrorResponse> handleValidation(
            MethodArgumentNotValidException exception,
            HttpServletRequest request
    ) {
        String message = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(DefaultMessageSourceResolvable::getDefaultMessage)
                .orElse(INVALID_REQUEST_MESSAGE);
        return build(HttpStatus.UNPROCESSABLE_CONTENT, VALIDATION_ERROR, message, request);
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class
    })
    public ResponseEntity<PanelErrorResponse> handleUnreadable(Exception exception, HttpServletRequest request) {
        return build(HttpStatus.UNPROCESSABLE_CONTENT, VALIDATION_ERROR, INVALID_REQUEST_MESSAGE, request);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<PanelErrorResponse> handleConflict(
            DataIntegrityViolationException exception,
            HttpServletRequest request
    ) {
        // Respaldo ante condiciones de carrera: los índices únicos de la base rechazan el duplicado.
        log.warn("Integrity violation on {}: {}", request.getRequestURI(),
                exception.getMostSpecificCause().getMessage());
        return build(
                HttpStatus.CONFLICT,
                "CONFLICT",
                "The record conflicts with an existing one. Refresh and try again.",
                request
        );
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<PanelErrorResponse> handleUnexpected(Exception exception, HttpServletRequest request) {
        log.error("Unhandled exception on {}", request.getRequestURI(), exception);
        return build(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "An unexpected error occurred. Try again in a few minutes.",
                request
        );
    }

    private ResponseEntity<PanelErrorResponse> build(
            HttpStatus status,
            String code,
            String message,
            HttpServletRequest request
    ) {
        return build(status, code, message, null, request);
    }

    private ResponseEntity<PanelErrorResponse> build(
            HttpStatus status,
            String code,
            String message,
            Map<String, Object> details,
            HttpServletRequest request
    ) {
        return ResponseEntity.status(status)
                .body(new PanelErrorResponse(code, message, Instant.now(), request.getRequestURI(), details));
    }
}
