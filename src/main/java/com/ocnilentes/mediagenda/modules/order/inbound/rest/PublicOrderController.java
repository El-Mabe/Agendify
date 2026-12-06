package com.ocnilentes.mediagenda.modules.order.inbound.rest;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ocnilentes.mediagenda.modules.order.application.LabOrderService;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrderStatus;
import com.ocnilentes.mediagenda.shared.exception.PanelApi;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public order lookup for patients. Returns only the status: no personal data, prices or slot.
 * An unknown number gets the same 200 answer, so the response does not reveal which numbers exist.
 */
@PanelApi
@RestController
@RequestMapping("/api/v1/public/orders")
public class PublicOrderController {

    static final String NOT_AVAILABLE_MESSAGE = "Still at the lab or does not exist.";

    private final LabOrderService service;

    public PublicOrderController(LabOrderService service) {
        this.service = service;
    }

    @GetMapping("/{orderNumber}")
    public PublicOrderResponse lookup(@PathVariable String orderNumber) {
        return service.findPublicStatus(orderNumber)
                .map(status -> new PublicOrderResponse(status, null))
                .orElseGet(() -> new PublicOrderResponse(null, NOT_AVAILABLE_MESSAGE));
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PublicOrderResponse(
            @JsonInclude(JsonInclude.Include.ALWAYS) LabOrderStatus status,
            String message
    ) {
    }
}
