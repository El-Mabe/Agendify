package com.ocnilentes.mediagenda.modules.report.application;

import com.ocnilentes.mediagenda.modules.order.domain.model.LabOrder;
import com.ocnilentes.mediagenda.modules.order.domain.port.LabOrderRepository;
import com.ocnilentes.mediagenda.modules.seller.domain.model.Seller;
import com.ocnilentes.mediagenda.modules.seller.domain.port.SellerRepository;
import com.ocnilentes.mediagenda.shared.exception.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Weekly sales commission: a percentage of the sale price of every order delivered in the pay week
 * (Saturday to Friday, Bogotá time), grouped by the seller who owns the order's storage slot.
 */
@Service
public class CommissionReportService {

    private static final ZoneId CLINIC_ZONE = ZoneId.of("America/Bogota");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final int MAX_RATE_DECIMALS = 2;

    private final LabOrderRepository orderRepository;
    private final SellerRepository sellerRepository;
    private final BigDecimal defaultRate;
    private final Clock clock;

    @Autowired
    public CommissionReportService(
            LabOrderRepository orderRepository,
            SellerRepository sellerRepository,
            @Value("${reports.commissions.default-rate:3}") BigDecimal defaultRate
    ) {
        this(orderRepository, sellerRepository, defaultRate, Clock.system(CLINIC_ZONE));
    }

    CommissionReportService(
            LabOrderRepository orderRepository,
            SellerRepository sellerRepository,
            BigDecimal defaultRate,
            Clock clock
    ) {
        this.orderRepository = orderRepository;
        this.sellerRepository = sellerRepository;
        this.defaultRate = defaultRate;
        this.clock = clock;
    }

    /**
     * @param weekOf any day of the week to report; null means the current week
     * @param rate   commission percentage (e.g. 3 for 3%); null means the configured default
     */
    public CommissionReport weekly(LocalDate weekOf, BigDecimal rate) {
        BigDecimal percent = validateRate(rate == null ? defaultRate : rate);
        PayWeek week = PayWeek.containing(weekOf == null ? LocalDate.now(clock.withZone(CLINIC_ZONE)) : weekOf);
        List<LabOrder> orders = orderRepository.findDeliveredBetween(
                week.startInstant(CLINIC_ZONE),
                week.endInstant(CLINIC_ZONE)
        );

        List<Seller> sellers = sellerRepository.findAll();
        Map<String, Seller> byId = sellers.stream().collect(Collectors.toMap(Seller::id, Function.identity()));
        Map<String, Seller> activeBySlot = sellers.stream()
                .filter(Seller::active)
                .collect(Collectors.toMap(seller -> slotKey(seller.storageSlot()), Function.identity(),
                        (first, second) -> first));

        Map<String, List<CommissionItem>> itemsBySeller = new LinkedHashMap<>();
        List<CommissionItem> unassigned = new ArrayList<>();
        for (LabOrder order : orders) {
            CommissionItem item = CommissionItem.of(order, percent);
            Optional<Seller> seller = sellerOf(order, byId, activeBySlot);
            if (seller.isPresent()) {
                itemsBySeller.computeIfAbsent(seller.get().id(), id -> new ArrayList<>()).add(item);
            } else {
                unassigned.add(item);
            }
        }

        List<SellerCommission> rows = itemsBySeller.entrySet().stream()
                .map(entry -> SellerCommission.of(byId.get(entry.getKey()), entry.getValue()))
                .sorted(Comparator.comparing(SellerCommission::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
        SellerCommission unassignedRow = unassigned.isEmpty() ? null : SellerCommission.of(null, unassigned);
        List<CommissionItem> all = new ArrayList<>(unassigned);
        rows.forEach(row -> all.addAll(row.items()));
        return new CommissionReport(week.start(), week.end(), percent, Totals.of(all), rows, unassignedRow);
    }

    /**
     * The seller fixed at delivery; orders delivered before sellers existed fall back to the active
     * seller who owns their slot today.
     */
    private static Optional<Seller> sellerOf(LabOrder order, Map<String, Seller> byId, Map<String, Seller> bySlot) {
        if (order.sellerId() != null) {
            return Optional.ofNullable(byId.get(order.sellerId()));
        }
        if (!StringUtils.hasText(order.storageSlot())) {
            return Optional.empty();
        }
        return Optional.ofNullable(bySlot.get(slotKey(order.storageSlot())));
    }

    private static String slotKey(String slot) {
        return slot.trim().toLowerCase(Locale.ROOT);
    }

    private static BigDecimal validateRate(BigDecimal rate) {
        boolean valid = rate.signum() > 0
                && rate.compareTo(HUNDRED) <= 0
                && rate.stripTrailingZeros().scale() <= MAX_RATE_DECIMALS;
        if (!valid) {
            throw ApiException.unprocessable(
                    "INVALID_RATE",
                    "The commission rate must be greater than 0 and at most 100, with up to two decimals."
            );
        }
        // 3.00 se muestra como 3 y 10 no como 1E+1.
        BigDecimal stripped = rate.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    /** Commission of one price, rounded half-up to whole pesos. */
    static long commissionOf(long price, BigDecimal percent) {
        return BigDecimal.valueOf(price).multiply(percent).divide(HUNDRED, 0, RoundingMode.HALF_UP).longValueExact();
    }

    public record CommissionReport(
            LocalDate weekStart,
            LocalDate weekEnd,
            BigDecimal rate,
            Totals totals,
            List<SellerCommission> sellers,
            SellerCommission unassigned
    ) {
    }

    public record Totals(int orders, long sales, long commission) {
        static Totals of(List<CommissionItem> items) {
            return new Totals(
                    items.size(),
                    items.stream().mapToLong(CommissionItem::price).sum(),
                    items.stream().mapToLong(CommissionItem::commission).sum()
            );
        }
    }

    /** One seller's line; seller fields are null for the "unassigned" line. */
    public record SellerCommission(
            String sellerId,
            String name,
            String storageSlot,
            int orders,
            long sales,
            long commission,
            List<CommissionItem> items
    ) {
        static SellerCommission of(Seller seller, List<CommissionItem> items) {
            Totals totals = Totals.of(items);
            return new SellerCommission(
                    seller == null ? null : seller.id(),
                    seller == null ? null : seller.name(),
                    seller == null ? null : seller.storageSlot(),
                    totals.orders(),
                    totals.sales(),
                    totals.commission(),
                    List.copyOf(items)
            );
        }
    }

    public record CommissionItem(
            String orderId,
            String orderNumber,
            String patientName,
            String lensType,
            String storageSlot,
            long price,
            Instant deliveredAt,
            long commission
    ) {
        static CommissionItem of(LabOrder order, BigDecimal percent) {
            return new CommissionItem(
                    order.id(),
                    order.orderNumber(),
                    order.patientName(),
                    order.lensType(),
                    order.storageSlot(),
                    order.price(),
                    order.deliveredAt(),
                    commissionOf(order.price(), percent)
            );
        }
    }
}
