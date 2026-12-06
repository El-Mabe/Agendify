package com.ocnilentes.mediagenda.shared.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Map;

/**
 * Same shape as {@link ApiErrorResponse} plus optional details, used by the web panel endpoints.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PanelErrorResponse(
        String code,
        String message,
        Instant timestamp,
        String path,
        Map<String, Object> details
) {
}
