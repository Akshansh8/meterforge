package dev.meterforge.invoice;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import dev.meterforge.common.BadRequestException;
import dev.meterforge.common.ConflictException;
import dev.meterforge.common.NotFoundException;
import dev.meterforge.customer.CustomerRepository;
import dev.meterforge.event.UsageEventRepository;
import dev.meterforge.event.UsageEventRepository.MeterUsageRow;
import dev.meterforge.invoice.InvoiceDtos.InvoiceResponse;
import dev.meterforge.invoice.InvoiceDtos.LineResponse;
import dev.meterforge.invoice.InvoiceLine.Kind;
import dev.meterforge.invoice.InvoiceLineRepository.BilledRow;
import dev.meterforge.meter.Meter;
import dev.meterforge.meter.MeterRepository;
import dev.meterforge.plan.Plan;
import dev.meterforge.plan.PlanRepository;
import dev.meterforge.pricing.PricingEngine;
import dev.meterforge.pricing.PricingEngine.Tier;
import dev.meterforge.subscription.Subscription;
import dev.meterforge.subscription.SubscriptionRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Generates and reads invoices. Rules (DECISIONS.md 012 and 013):
 * <ul>
 *   <li>One invoice per customer per UTC calendar month; generating it again returns the existing one.</li>
 *   <li>Only finished months can be invoiced.</li>
 *   <li>Usage is priced with the plan of the customer's subscription for that month.</li>
 *   <li>An invoice is never rewritten. Usage that arrived late for an already-invoiced month is billed as
 *       ADJUSTMENT lines on the next invoice.</li>
 * </ul>
 */
@Service
public class InvoiceService {

    /** The outcome of a generation attempt: the invoice, and whether this call created it. */
    public record Generated(InvoiceResponse invoice, boolean created) {
    }

    private final InvoiceRepository invoices;
    private final InvoiceLineRepository lines;
    private final UsageEventRepository events;
    private final CustomerRepository customers;
    private final SubscriptionRepository subscriptions;
    private final PlanRepository plans;
    private final MeterRepository meters;

    public InvoiceService(InvoiceRepository invoices, InvoiceLineRepository lines, UsageEventRepository events,
                          CustomerRepository customers, SubscriptionRepository subscriptions,
                          PlanRepository plans, MeterRepository meters) {
        this.invoices = invoices;
        this.lines = lines;
        this.events = events;
        this.customers = customers;
        this.subscriptions = subscriptions;
        this.plans = plans;
        this.meters = meters;
    }

    public static YearMonth parsePeriod(String period) {
        try {
            return YearMonth.parse(period);
        } catch (RuntimeException e) {
            throw new BadRequestException("period must look like 2026-03");
        }
    }

    /** Only finished UTC months can be invoiced, so a total is never computed from half a month. */
    public static void requireEnded(YearMonth period) {
        if (utc(period.plusMonths(1).atDay(1)).isAfter(Instant.now())) {
            throw new BadRequestException("period " + period + " has not ended yet");
        }
    }

    @Transactional
    public Generated generate(UUID customerId, YearMonth period) {
        requireEnded(period);
        LocalDate periodStart = period.atDay(1);
        LocalDate periodEnd = period.plusMonths(1).atDay(1);
        if (!customers.existsById(customerId)) {
            throw new NotFoundException("customer not found");
        }
        // Held until commit: everything below (existing invoice, already-billed amounts) is read after any
        // concurrent generation for this customer has committed, so late usage is adjusted exactly once.
        invoices.lockCustomerForInvoicing(customerId);
        var existing = invoices.findByCustomerIdAndPeriodStart(customerId, periodStart);
        if (existing.isPresent()) {
            return new Generated(toResponse(existing.get()), false);
        }

        Plan plan = planFor(customerId, periodStart, periodEnd)
                .orElseThrow(() -> new ConflictException("customer has no subscription covering " + period));

        List<InvoiceLine> newLines = new ArrayList<>();
        UUID invoiceId = UUID.randomUUID();

        // 1. Usage of this month.
        for (MeterUsageRow usage : events.usageByMeter(customerId, utc(periodStart), utc(periodEnd))) {
            long amount = priceOrFail(plan, usage.getMeterId(), usage.getMeterCode(), usage.getTotalQuantity());
            newLines.add(new InvoiceLine(invoiceId, usage.getMeterId(), Kind.USAGE, periodStart,
                    usage.getTotalQuantity(), amount));
        }

        // 2. Late usage for months that were already invoiced.
        for (Invoice earlier : invoices.findByCustomerIdAndPeriodStartLessThanOrderByPeriodStart(
                customerId, periodStart)) {
            newLines.addAll(adjustments(invoiceId, customerId, earlier, plan.getCurrency()));
        }

        long total = 0;
        for (InvoiceLine line : newLines) {
            total = Math.addExact(total, line.getAmountMinor());
        }

        int inserted = invoices.insertIfAbsent(invoiceId, customerId, periodStart, periodEnd, plan.getCurrency(),
                total, Instant.now());
        if (inserted == 0) {
            // A concurrent run created it first; ours is discarded and theirs is the invoice.
            var winner = invoices.findByCustomerIdAndPeriodStart(customerId, periodStart).orElseThrow();
            return new Generated(toResponse(winner), false);
        }
        lines.saveAll(newLines);
        return new Generated(toResponse(invoices.findById(invoiceId).orElseThrow()), true);
    }

    @Transactional(readOnly = true)
    public InvoiceResponse get(UUID invoiceId) {
        return toResponse(invoices.findById(invoiceId).orElseThrow(() -> new NotFoundException("invoice not found")));
    }

    @Transactional(readOnly = true)
    public List<InvoiceResponse> listForCustomer(UUID customerId) {
        if (!customers.existsById(customerId)) {
            throw new NotFoundException("customer not found");
        }
        return invoices.findByCustomerIdOrderByPeriodStartDesc(customerId).stream().map(this::toResponse).toList();
    }

    /**
     * Compares what an earlier month's usage is worth now with what has been billed for it so far (across all
     * invoices) and bills the difference. Months whose plan is in another currency, or that have no subscription
     * any more, are skipped (DECISIONS.md 013).
     */
    private List<InvoiceLine> adjustments(UUID invoiceId, UUID customerId, Invoice earlier, String currency) {
        LocalDate start = earlier.getPeriodStart();
        Plan earlierPlan = planFor(customerId, start, earlier.getPeriodEnd()).orElse(null);
        if (earlierPlan == null || !earlierPlan.getCurrency().equals(currency)) {
            return List.of();
        }
        Map<UUID, MeterUsageRow> nowUsage = events
                .usageByMeter(customerId, utc(start), utc(earlier.getPeriodEnd())).stream()
                .collect(Collectors.toMap(MeterUsageRow::getMeterId, r -> r));
        Map<UUID, BilledRow> billed = lines.billedForPeriod(customerId, start).stream()
                .collect(Collectors.toMap(BilledRow::getMeterId, r -> r));

        Set<UUID> meterIds = new LinkedHashSet<>(nowUsage.keySet());
        meterIds.addAll(billed.keySet());
        List<InvoiceLine> result = new ArrayList<>();
        for (UUID meterId : meterIds) {
            MeterUsageRow usage = nowUsage.get(meterId);
            BilledRow already = billed.get(meterId);
            long trueQty = usage == null ? 0 : usage.getTotalQuantity();
            long billedQty = already == null ? 0 : already.getQuantity();
            long billedAmount = already == null ? 0 : already.getAmountMinor();
            if (trueQty == billedQty) {
                continue;
            }
            String code = usage == null ? meterId.toString() : usage.getMeterCode();
            long shouldBe = priceOrFail(earlierPlan, meterId, code, trueQty);
            result.add(new InvoiceLine(invoiceId, meterId, Kind.ADJUSTMENT, start, trueQty - billedQty,
                    Math.subtractExact(shouldBe, billedAmount)));
        }
        return result;
    }

    private java.util.Optional<Plan> planFor(UUID customerId, LocalDate periodStart, LocalDate periodEnd) {
        List<Subscription> covering = subscriptions.findOverlapping(customerId, periodStart,
                periodEnd.minusDays(1));
        return covering.stream().findFirst().flatMap(s -> plans.findById(s.getPlanId()));
    }

    private long priceOrFail(Plan plan, UUID meterId, String meterCode, long quantity) {
        List<Tier> tiers = plan.getTiers().stream().filter(t -> t.getMeterId().equals(meterId))
                .map(t -> new Tier(t.getFromQty(), t.getToQty(), t.getUnitPriceMinor())).toList();
        if (tiers.isEmpty()) {
            throw new ConflictException("plan '" + plan.getName() + "' has no pricing for meter " + meterCode);
        }
        try {
            return PricingEngine.price(tiers, quantity);
        } catch (ArithmeticException e) {
            throw new ConflictException("amount for meter " + meterCode + " is too large to represent");
        }
    }

    private InvoiceResponse toResponse(Invoice invoice) {
        List<InvoiceLine> invoiceLines = lines.findByInvoiceIdOrderByUsagePeriodStartAscKindAsc(invoice.getId());
        Map<UUID, String> codes = new HashMap<>();
        meters.findAllById(invoiceLines.stream().map(InvoiceLine::getMeterId).collect(Collectors.toSet()))
                .forEach((Meter m) -> codes.put(m.getId(), m.getCode()));
        List<LineResponse> responseLines = invoiceLines.stream()
                .map(l -> new LineResponse(l.getMeterId(), codes.get(l.getMeterId()), l.getKind(),
                        l.getUsagePeriodStart(), l.getQuantity(), l.getAmountMinor()))
                .sorted(java.util.Comparator.comparing(LineResponse::usagePeriodStart)
                        .thenComparing(LineResponse::kind).thenComparing(LineResponse::meterCode))
                .toList();
        return new InvoiceResponse(invoice.getId(), invoice.getCustomerId(), invoice.getPeriodStart(),
                invoice.getPeriodEnd(), invoice.getCurrency(), invoice.getTotalMinor(), invoice.getGeneratedAt(),
                responseLines);
    }

    private static Instant utc(LocalDate date) {
        return date.atStartOfDay(ZoneOffset.UTC).toInstant();
    }
}
