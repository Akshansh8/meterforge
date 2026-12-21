package dev.meterforge.subscription;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** The API contract for subscriptions. */
public final class SubscriptionDtos {

    private SubscriptionDtos() {
    }

    /** Dates are calendar dates; endDate is optional (open-ended) and must not be before startDate. */
    public record CreateSubscriptionRequest(
            @NotNull UUID customerId,
            @NotNull UUID planId,
            @NotNull LocalDate startDate,
            LocalDate endDate) {
    }

    public record SubscriptionResponse(UUID id, UUID customerId, UUID planId, LocalDate startDate,
                                       LocalDate endDate, Instant createdAt) {
        static SubscriptionResponse of(Subscription s) {
            return new SubscriptionResponse(s.getId(), s.getCustomerId(), s.getPlanId(), s.getStartDate(),
                    s.getEndDate(), s.getCreatedAt());
        }
    }
}
