package com.ocnilentes.mediagenda.modules.order.application;

import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrder;
import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrderStatus;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderDateType;
import com.ocnilentes.mediagenda.modules.order.domain.model.OrderSort;
import com.ocnilentes.mediagenda.modules.order.domain.port.LabOrderRepository;
import com.ocnilentes.mediagenda.modules.seller.domain.model.Seller;
import com.ocnilentes.mediagenda.modules.seller.domain.port.SellerRepository;
import com.ocnilentes.mediagenda.modules.whatsapp.application.WhatsappPhoneNormalizer;
import com.ocnilentes.mediagenda.shared.config.OrderNotificationProperties;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import com.ocnilentes.mediagenda.shared.util.TextNormalizer;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class LabOrderService {

    static final int MAX_BATCH_SIZE = 200;
    static final int MAX_RANGE_DAYS = 31;
    static final int MAX_ALL_DATES_RESULTS = 50;
    static final int MIN_QUERY_LENGTH = 3;
    static final int DEFAULT_OVERDUE_DAYS = 7;
    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/Bogota");
    private static final BigDecimal MAX_AMOUNT = BigDecimal.valueOf(1_000_000_000L);

    private final LabOrderRepository repository;
    private final SellerRepository sellerRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final OrderNotificationProperties notificationProperties;
    private final Clock clock;

    @Autowired
    public LabOrderService(
            LabOrderRepository repository,
            SellerRepository sellerRepository,
            ApplicationEventPublisher eventPublisher,
            OrderNotificationProperties notificationProperties
    ) {
        this(repository, sellerRepository, eventPublisher, notificationProperties, Clock.system(CLINIC_ZONE));
    }

    LabOrderService(
            LabOrderRepository repository,
            SellerRepository sellerRepository,
            ApplicationEventPublisher eventPublisher,
            OrderNotificationProperties notificationProperties,
            Clock clock
    ) {
        this.repository = repository;
        this.sellerRepository = sellerRepository;
        this.eventPublisher = eventPublisher;
        this.notificationProperties = notificationProperties;
        this.clock = clock;
    }

    /**
     * With {@code from}: orders in a date range. Without it: orders of any date matching {@code query} and/or
     * {@code status}, by arrival date ({@code sort}), at most {@link #MAX_ALL_DATES_RESULTS}.
     */
    public List<LabOrder> search(
            OrderDateType dateType,
            LocalDate from,
            LocalDate to,
            String query,
            LabOrderStatus status,
            OrderSort sort
    ) {
        if (from == null) {
            return searchAllDates(dateType, to, query, status, sort);
        }
        LocalDate end = to == null ? from : to;
        if (end.isBefore(from)) {
            throw ApiException.unprocessable("INVALID_RANGE", "The 'to' date must not be before 'from'.");
        }
        if (ChronoUnit.DAYS.between(from, end) >= MAX_RANGE_DAYS) {
            throw ApiException.unprocessable(
                    "RANGE_TOO_LARGE",
                    "The date range cannot exceed " + MAX_RANGE_DAYS + " days."
            );
        }
        OrderDateType type = dateType == null ? OrderDateType.ARRIVAL : dateType;
        return repository.search(type, from, end, normalizeQuery(query), status);
    }

    private List<LabOrder> searchAllDates(
            OrderDateType dateType,
            LocalDate to,
            String query,
            LabOrderStatus status,
            OrderSort sort
    ) {
        if (to != null || dateType != null) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "'to' and 'dateType' require a 'from' date.");
        }
        String normalized = normalizeQuery(query);
        if (normalized == null && status == null) {
            throw ApiException.unprocessable("VALIDATION_ERROR", "Send a 'from' date, a query or a status.");
        }
        if (normalized != null && normalized.length() < MIN_QUERY_LENGTH) {
            throw ApiException.unprocessable(
                    "QUERY_TOO_SHORT",
                    "The query must have at least " + MIN_QUERY_LENGTH + " characters."
            );
        }
        boolean oldestFirst = sort == OrderSort.ARRIVAL_ASC;
        return repository.searchAllDates(normalized, status, oldestFirst, MAX_ALL_DATES_RESULTS);
    }

    /**
     * Orders waiting to be picked up, and how many of them are overdue (arrived {@code overdueDays} or more
     * days ago, Bogotá time).
     */
    public OrdersSummary summary() {
        List<Integer> reminderDays = notificationProperties.reminderDays();
        // Vencida = ya pasó el último recordatorio de recogida.
        int overdueDays = reminderDays == null || reminderDays.isEmpty()
                ? DEFAULT_OVERDUE_DAYS
                : reminderDays.getLast();
        LocalDate cutoff = LocalDate.now(clock).minusDays(overdueDays);
        long pending = repository.countByStatus(LabOrderStatus.READY);
        if (pending == 0) {
            return new OrdersSummary(0, 0, overdueDays, null);
        }
        return new OrdersSummary(
                pending,
                repository.countReadyArrivedOnOrBefore(cutoff),
                overdueDays,
                repository.oldestReadyArrival().orElse(null)
        );
    }

    public record OrdersSummary(long pending, long overdue, int overdueDays, LocalDate oldestPendingArrival) {
    }

    /**
     * Status for the public lookup. Empty when the number is unknown or invalid.
     */
    public Optional<LabOrderStatus> findPublicStatus(String orderNumber) {
        if (!StringUtils.hasText(orderNumber) || orderNumber.trim().length() > 40) {
            return Optional.empty();
        }
        return repository.findByOrderNumber(orderNumber.trim().toUpperCase(Locale.ROOT)).map(LabOrder::status);
    }

    /**
     * Registers a single arrived order, with the same rules as a batch of one.
     */
    @Transactional
    public LabOrder registerArrival(NewOrder order, String userId) {
        return registerArrivals(Collections.singletonList(order), userId).getFirst();
    }

    /**
     * Registers a batch of arrived orders. All or nothing: any invalid or duplicated order rejects the batch.
     */
    @Transactional
    public List<LabOrder> registerArrivals(List<NewOrder> orders, String userId) {
        if (orders == null || orders.isEmpty()) {
            throw ApiException.unprocessable("EMPTY_BATCH", "The batch must contain at least one order.");
        }
        if (orders.size() > MAX_BATCH_SIZE) {
            throw ApiException.unprocessable(
                    "BATCH_TOO_LARGE",
                    "A batch cannot contain more than " + MAX_BATCH_SIZE + " orders."
            );
        }
        LocalDate today = LocalDate.now(clock);
        List<LabOrder> validated = new ArrayList<>();
        Map<String, Integer> indexByNumber = new HashMap<>();
        for (int index = 0; index < orders.size(); index++) {
            LabOrder order = validate(orders.get(index), index, today, userId);
            Integer previous = indexByNumber.putIfAbsent(order.orderNumber(), index);
            if (previous != null) {
                throw duplicateOrderNumber(order.orderNumber(), index, "is repeated in the batch");
            }
            validated.add(order);
        }
        Set<String> existing = repository.findExistingOrderNumbers(indexByNumber.keySet());
        if (!existing.isEmpty()) {
            String number = validated.stream()
                    .map(LabOrder::orderNumber)
                    .filter(existing::contains)
                    .findFirst()
                    .orElseThrow();
            throw duplicateOrderNumber(number, indexByNumber.get(number), "already exists");
        }

        List<LabOrder> saved = repository.insertAll(validated);
        // Solo las órdenes listas se avisan; las ya entregadas nunca reciben WhatsApp.
        List<String> readyIds = saved.stream()
                .filter(order -> order.status() == LabOrderStatus.READY)
                .map(LabOrder::id)
                .toList();
        if (!readyIds.isEmpty()) {
            eventPublisher.publishEvent(new LabOrdersArrivedEvent(readyIds));
        }
        return saved;
    }

    @Transactional
    public LabOrder update(String id, OrderChanges changes, String userId) {
        LabOrder order = repository.findById(id)
                .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "Order not found."));
        if (changes.hasStorageSlot()) {
            String slot = validateStorageSlot(changes.storageSlot(), null);
            // La casilla dice de quién es la comisión: entregada la orden, ya no cambia.
            if (order.status() == LabOrderStatus.DELIVERED && !Objects.equals(slot, order.storageSlot())) {
                throw ApiException.unprocessable(
                        "ORDER_LOCKED",
                        "The storage slot of a delivered order cannot be changed."
                );
            }
            order = order.withStorageSlot(slot);
        }
        if (changes.status() != null) {
            order = applyStatus(order, changes.status(), userId);
        }
        return repository.update(order);
    }

    private LabOrder applyStatus(LabOrder order, String requested, String userId) {
        LabOrderStatus target = parseStatus(requested);
        if (target == order.status()) {
            return order;
        }
        if (target == LabOrderStatus.READY) {
            throw ApiException.unprocessable(
                    "INVALID_STATUS_TRANSITION",
                    "A delivered order cannot go back to ready."
            );
        }
        return order.delivered(clock.instant(), userId, sellerFor(order.storageSlot()).id());
    }

    /**
     * The active seller who owns the storage slot; an order cannot be delivered without one.
     */
    private Seller sellerFor(String storageSlot) {
        if (!StringUtils.hasText(storageSlot)) {
            throw ApiException.unprocessable(
                    "SLOT_REQUIRED",
                    "Assign the seller's storage slot before delivering the order."
            );
        }
        return sellerRepository.findActiveBySlot(storageSlot)
                .orElseThrow(() -> ApiException.unprocessable(
                        "UNKNOWN_SLOT",
                        "No active seller has storage slot " + storageSlot + "."
                ).withDetails(Map.of("storageSlot", storageSlot)));
    }

    /**
     * Status of a new order (READY when not sent); a DELIVERED one gets its seller now.
     */
    private LabOrder applyArrivalStatus(LabOrder order, String requested, int index, String userId) {
        try {
            if (requested == null || parseStatus(requested) == LabOrderStatus.READY) {
                return order;
            }
            return order.delivered(clock.instant(), userId, sellerFor(order.storageSlot()).id());
        } catch (ApiException exception) {
            Map<String, Object> details = details(index, order.orderNumber(), null);
            if (exception.getDetails() != null) {
                details.putAll(exception.getDetails());
            }
            throw exception.withDetails(details);
        }
    }

    private static LabOrderStatus parseStatus(String value) {
        try {
            return LabOrderStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw ApiException.unprocessable("INVALID_STATUS", "Status must be READY or DELIVERED.");
        }
    }

    private LabOrder validate(NewOrder order, int index, LocalDate today, String userId) {
        if (order == null) {
            throw invalid("VALIDATION_ERROR", "Order data is missing.", index, null);
        }
        String number = requireText(order.orderNumber(), 40, "INVALID_ORDER_NUMBER",
                "Order number is required (max 40 characters).", index, null);
        // Se guarda en mayúsculas para que "oc-7" y "OC-7" cuenten como el mismo número.
        number = number.toUpperCase(Locale.ROOT);
        String laboratory = requireText(order.laboratory(), 120, "INVALID_LABORATORY",
                "Laboratory is required (max 120 characters).", index, number);
        String patientName = requireText(order.patientName(), 200, "INVALID_PATIENT_NAME",
                "Patient name is required (max 200 characters).", index, number);
        String lensType = requireText(order.lensType(), 120, "INVALID_LENS_TYPE",
                "Lens type is required (max 120 characters).", index, number);
        if (order.saleDate() == null || order.saleDate().isAfter(today)) {
            throw invalid("INVALID_SALE_DATE", "Sale date is required and cannot be in the future.", index, number);
        }
        if (!WhatsappPhoneNormalizer.isLikelyPhone(order.phone())) {
            throw invalid("INVALID_PHONE", "Phone number is not valid.", index, number);
        }
        // El costo es opcional: se usará en un reporte de utilidad más adelante.
        Long cost = order.cost() == null ? null : validateAmount(order.cost(), "cost", index, number);
        long price = validateAmount(order.price(), "price", index, number);
        LabOrder created = new LabOrder(
                UUID.randomUUID().toString(),
                number,
                laboratory,
                order.saleDate(),
                today,
                patientName,
                WhatsappPhoneNormalizer.normalize(order.phone()),
                lensType,
                cost,
                price,
                validateStorageSlot(order.storageSlot(), index),
                LabOrderStatus.READY,
                userId,
                null,
                null,
                null
        );
        return applyArrivalStatus(created, order.status(), index, userId);
    }

    private static long validateAmount(BigDecimal amount, String field, int index, String number) {
        boolean valid = amount != null
                && amount.signum() >= 0
                && amount.compareTo(MAX_AMOUNT) <= 0
                && amount.stripTrailingZeros().scale() <= 0;
        if (!valid) {
            throw invalid("INVALID_AMOUNT",
                    "The " + field + " must be a whole number of pesos, zero or greater.", index, number)
                    .withDetails(details(index, number, field));
        }
        return amount.longValueExact();
    }

    private static String validateStorageSlot(String value, Integer index) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String slot = value.trim();
        if (slot.length() > 20) {
            throw invalid("INVALID_STORAGE_SLOT", "Storage slot cannot exceed 20 characters.", index, null);
        }
        return slot;
    }

    private static String requireText(
            String value,
            int maxLength,
            String code,
            String message,
            int index,
            String number
    ) {
        if (!StringUtils.hasText(value) || value.trim().length() > maxLength) {
            throw invalid(code, message, index, number);
        }
        return value.trim();
    }

    private static String normalizeQuery(String query) {
        if (!StringUtils.hasText(query)) {
            return null;
        }
        String normalized = TextNormalizer.forSearch(query).replace("%", "").replace("_", "");
        // Un teléfono escrito con espacios o guiones se busca solo por sus dígitos.
        if (normalized.matches("[0-9 +()-]+")) {
            normalized = normalized.replaceAll("[^0-9]", "");
        }
        return normalized.isEmpty() ? null : normalized;
    }

    private static ApiException duplicateOrderNumber(String number, int index, String reason) {
        return ApiException.conflict("DUPLICATE_ORDER_NUMBER", "Order number " + number + " " + reason + ".")
                .withDetails(details(index, number, null));
    }

    private static ApiException invalid(String code, String message, Integer index, String number) {
        ApiException exception = ApiException.unprocessable(code, message);
        return index == null ? exception : exception.withDetails(details(index, number, null));
    }

    private static Map<String, Object> details(int index, String number, String field) {
        Map<String, Object> details = new HashMap<>();
        details.put("index", index);
        if (number != null) {
            details.put("orderNumber", number);
        }
        if (field != null) {
            details.put("field", field);
        }
        return details;
    }

    public record NewOrder(
            String orderNumber,
            String laboratory,
            LocalDate saleDate,
            String patientName,
            String phone,
            String lensType,
            BigDecimal cost,
            BigDecimal price,
            String storageSlot,
            String status
    ) {
    }

    /**
     * Requested changes; hasStorageSlot distinguishes "clear the slot" from "not sent".
     */
    public record OrderChanges(String status, boolean hasStorageSlot, String storageSlot) {
    }
}
