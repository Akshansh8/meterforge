package dev.meterforge.plan;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** The API contract for plans. Entities never leave the service layer. */
public final class PlanDtos {

    private PlanDtos() {
    }

    public record TierRequest(
            @NotNull UUID meterId,
            @NotNull @PositiveOrZero Long fromQty,
            @PositiveOrZero Long toQty,
            @NotNull @PositiveOrZero Long unitPriceMinor) {
    }

    public record CreatePlanRequest(
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Pattern(regexp = "[A-Z]{3}", message = "must be a 3-letter uppercase ISO currency code") String currency,
            @NotEmpty List<@Valid @NotNull TierRequest> tiers) {
    }

    public record TierResponse(UUID id, UUID meterId, long fromQty, Long toQty, long unitPriceMinor) {
        static TierResponse of(PlanTier t) {
            return new TierResponse(t.getId(), t.getMeterId(), t.getFromQty(), t.getToQty(), t.getUnitPriceMinor());
        }
    }

    public record PlanResponse(UUID id, String name, String currency, List<TierResponse> tiers, Instant createdAt) {
        static PlanResponse of(Plan p) {
            return new PlanResponse(p.getId(), p.getName(), p.getCurrency(),
                    p.getTiers().stream().map(TierResponse::of).toList(), p.getCreatedAt());
        }
    }
}
