package com.ocnilentes.mediagenda.modules.patient.inbound.rest;

import com.ocnilentes.mediagenda.modules.patient.application.PatientService;
import com.ocnilentes.mediagenda.modules.patient.domain.exception.PatientException;
import com.ocnilentes.mediagenda.modules.patient.domain.model.Patient;
import com.ocnilentes.mediagenda.modules.whatsapp.application.WhatsappPhoneNormalizer;
import com.ocnilentes.mediagenda.shared.config.PanelProperties;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import com.ocnilentes.mediagenda.shared.exception.PanelApi;
import com.ocnilentes.mediagenda.shared.security.FixedWindowRateLimiter;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only patient lookup to prefill the appointment form. It is a POST so the document number
 * never ends up in URLs or access logs. Each lookup is audited with the user id and the result only.
 */
@PanelApi
@RestController
@RequestMapping("/api/v1/panel/patients")
public class PanelPatientController {

    private static final Logger log = LoggerFactory.getLogger(PanelPatientController.class);

    private final PatientService service;
    private final FixedWindowRateLimiter lookupLimiter;

    public PanelPatientController(PatientService service, PanelProperties properties) {
        this.service = service;
        PanelProperties.Limit limit = properties.rateLimit().patientLookup();
        this.lookupLimiter = new FixedWindowRateLimiter(limit.maxRequests(), limit.window(), Clock.systemUTC());
    }

    @PostMapping("/lookup")
    public PatientLookupResponse lookup(
            @AuthenticationPrincipal Jwt jwt,
            @RequestBody(required = false) PatientLookupRequest request,
            HttpServletResponse response
    ) {
        // Antes de validar: las cédulas inválidas y las no encontradas también cuentan.
        long retryAfter = lookupLimiter.tryAcquire(jwt.getSubject());
        String userId = safeForLog(jwt.getSubject());
        if (retryAfter > 0) {
            log.warn("Patient lookup rate limited user={}", userId);
            response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
            throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMITED",
                    "Too many requests. Try again in a moment."
            );
        }
        Optional<Patient> patient = find(request == null ? null : request.documentNumber(), userId);
        log.info("Patient lookup user={} result={}", userId, patient.isPresent() ? "FOUND" : "NOT_FOUND");
        return patient.map(PatientLookupResponse::from).orElse(PatientLookupResponse.NOT_FOUND);
    }

    private Optional<Patient> find(String documentNumber, String userId) {
        try {
            return service.findByCedula(documentNumber);
        } catch (PatientException exception) {
            log.info("Patient lookup user={} result=INVALID", userId);
            throw ApiException.unprocessable(
                    "INVALID_DOCUMENT_NUMBER",
                    "Document number must contain 6 to 10 digits."
            );
        }
    }

    // Sin saltos de línea ni otros caracteres con los que se pueda falsificar una línea del log.
    private static String safeForLog(String value) {
        return value.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    public record PatientLookupRequest(String documentNumber) {
    }

    public record PatientLookupResponse(boolean found, String patientName, String phone) {

        static final PatientLookupResponse NOT_FOUND = new PatientLookupResponse(false, null, null);

        static PatientLookupResponse from(Patient patient) {
            return new PatientLookupResponse(true, patient.fullName(), realPhone(patient.lastPhone()));
        }

        // El bot puede haber guardado un id interno de WhatsApp en lugar del celular.
        private static String realPhone(String stored) {
            return WhatsappPhoneNormalizer.isLikelyPhone(stored) && !WhatsappPhoneNormalizer.isMetaUserId(stored)
                    ? WhatsappPhoneNormalizer.normalize(stored)
                    : null;
        }
    }
}
