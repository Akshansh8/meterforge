package dev.meterforge.plan;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import dev.meterforge.common.BadRequestException;
import dev.meterforge.common.NotFoundException;
import dev.meterforge.meter.MeterRepository;
import dev.meterforge.plan.PlanDtos.CreatePlanRequest;
import dev.meterforge.plan.PlanDtos.PlanResponse;
import dev.meterforge.plan.PlanDtos.TierRequest;
import dev.meterforge.pricing.PricingEngine;
import dev.meterforge.pricing.PricingEngine.Tier;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlanService {

    private final PlanRepository plans;
    private final MeterRepository meters;

    public PlanService(PlanRepository plans, MeterRepository meters) {
        this.plans = plans;
        this.meters = meters;
    }

    @Transactional
    public PlanResponse create(CreatePlanRequest request) {
        validateTiers(request.tiers());

        Plan plan = new Plan(request.name(), request.currency());
        for (TierRequest t : request.tiers()) {
            plan.addTier(t.meterId(), t.fromQty(), t.toQty(), t.unitPriceMinor());
        }
        return PlanResponse.of(plans.saveAndFlush(plan));
    }

    @Transactional(readOnly = true)
    public PlanResponse get(UUID id) {
        return plans.findById(id).map(PlanResponse::of)
                .orElseThrow(() -> new NotFoundException("plan not found"));
    }

    /**
     * Each band is well formed, meters exist, a band is not declared twice, and the bands of each meter form a
     * complete price schedule (start at 0, no gaps or overlaps, last one open-ended) as defined by
     * {@link PricingEngine}. Rejecting a bad schedule here means invoicing never meets one.
     */
    private void validateTiers(List<TierRequest> tiers) {
        Set<String> seen = new HashSet<>();
        for (TierRequest t : tiers) {
            if (t.toQty() != null && t.toQty() <= t.fromQty()) {
                throw new BadRequestException("toQty must be greater than fromQty");
            }
            if (!seen.add(t.meterId() + ":" + t.fromQty())) {
                throw new BadRequestException("duplicate tier for the same meter and fromQty");
            }
        }
        Set<UUID> meterIds = tiers.stream().map(TierRequest::meterId).collect(Collectors.toSet());
        if (meters.findAllById(meterIds).size() != meterIds.size()) {
            throw new BadRequestException("tiers reference an unknown meter");
        }
        Map<UUID, List<Tier>> byMeter = tiers.stream().collect(Collectors.groupingBy(TierRequest::meterId,
                Collectors.mapping(t -> new Tier(t.fromQty(), t.toQty(), t.unitPriceMinor()), Collectors.toList())));
        byMeter.forEach((meterId, meterTiers) -> {
            try {
                PricingEngine.validate(meterTiers);
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("invalid tiers for meter " + meterId + ": " + e.getMessage());
            }
        });
    }
}
