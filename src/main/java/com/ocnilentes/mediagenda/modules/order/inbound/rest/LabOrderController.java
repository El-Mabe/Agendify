package com.ocnilentes.mediagenda.modules.order.inbound.rest;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.ocnilentes.mediagenda.modules.order.application.LabOrderService;
import com.ocnilentes.mediagenda.modules.order.application.OrderNotificationService;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrder;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrderStatus;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderDateType;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderSort;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import com.ocnilentes.mediagenda.shared.exception.PanelApi;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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
@RequestMapping("/api/v1/panel/orders")
public class LabOrderController {

    private static final String STATUS = "status";
    private static final String STORAGE_SLOT = "storageSlot";
    private static final Set<String> EDITABLE_FIELDS = Set.of(STATUS, STORAGE_SLOT);

    private final LabOrderService service;
    private final OrderNotificationService notificationService;

    public LabOrderController(LabOrderService service, OrderNotificationService notificationService) {
        this.service = service;
        this.notificationService = notificationService;
    }

    @GetMapping
    public List<OrderResponse> search(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) OrderDateType dateType,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) LabOrderStatus status,
            @RequestParam(required = false) OrderSort sort
    ) {
        return service.search(dateType, from, to, q, status, sort).stream().map(OrderResponse::from).toList();
    }

    @GetMapping("/summary")
    public LabOrderService.OrdersSummary summary() {
        return service.summary();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse registerArrival(
            @AuthenticationPrincipal Jwt jwt,
            @RequestBody LabOrderService.NewOrder request
    ) {
        return OrderResponse.from(service.registerArrival(request, jwt.getSubject()));
    }

    @PostMapping("/arrivals")
    public ArrivalsResponse registerArrivals(
            @AuthenticationPrincipal Jwt jwt,
            @RequestBody ArrivalsRequest request
    ) {
        List<LabOrder> saved = service.registerArrivals(request.orders(), jwt.getSubject());
        int delivered = (int) saved.stream().filter(order -> order.status() == LabOrderStatus.DELIVERED).count();
        if (delivered == saved.size()) {
            return new ArrivalsResponse(saved.size(), delivered, "NONE", null);
        }
        OrderNotificationService.NoticeSchedule notices = notificationService.nextNotices();
        return new ArrivalsResponse(saved.size(), delivered, notices.status(), notices.at());
    }

    @PatchMapping("/{id}")
    public OrderResponse update(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String id,
            @RequestBody Map<String, Object> body
    ) {
        return OrderResponse.from(service.update(id, toChanges(body), jwt.getSubject()));
    }

    private static LabOrderService.OrderChanges toChanges(Map<String, Object> body) {
        if (body == null || body.isEmpty()) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "Send status or storageSlot.");
        }
        for (String field : body.keySet()) {
            if (!EDITABLE_FIELDS.contains(field)) {
                throw ApiException.unprocessable(
                        "FIELD_NOT_EDITABLE",
                        "Only status and storageSlot can be changed."
                ).withDetails(Map.of("field", field));
            }
        }
        Object status = body.get(STATUS);
        Object slot = body.get(STORAGE_SLOT);
        if ((status != null && !(status instanceof String)) || (slot != null && !(slot instanceof String))) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "status and storageSlot must be text.");
        }
        return new LabOrderService.OrderChanges(
                (String) status,
                body.containsKey(STORAGE_SLOT),
                (String) slot
        );
    }

    public record ArrivalsRequest(List<LabOrderService.NewOrder> orders) {
    }

    /**
     * {@code noticeStatus}: SENDING (WhatsApp notices go out now), SCHEDULED (at {@code noticesAt}, Bogotá
     * time: Sunday, holiday or after hours), DISABLED, or NONE when every order was saved already delivered.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ArrivalsResponse(int received, int delivered, String noticeStatus, LocalDateTime noticesAt) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OrderResponse(
            String id,
            String orderNumber,
            String laboratory,
            LocalDate saleDate,
            LocalDate arrivalDate,
            String patientName,
            String phone,
            String lensType,
            Long cost,
            long price,
            Long profit,
            String storageSlot,
            LabOrderStatus status,
            Instant deliveredAt
    ) {
        static OrderResponse from(LabOrder order) {
            return new OrderResponse(
                    order.id(),
                    order.orderNumber(),
                    order.laboratory(),
                    order.saleDate(),
                    order.arrivalDate(),
                    order.patientName(),
                    order.phone(),
                    order.lensType(),
                    order.cost(),
                    order.price(),
                    order.profit(),
                    order.storageSlot(),
                    order.status(),
                    order.deliveredAt()
            );
        }
    }
}
