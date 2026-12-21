package dev.meterforge.subscription;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import dev.meterforge.common.BadRequestException;
import dev.meterforge.customer.CustomerRepository;
import dev.meterforge.plan.PlanRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/subscriptions")
public class SubscriptionController {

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

    private final SubscriptionRepository subscriptions;
    private final CustomerRepository customers;
    private final PlanRepository plans;

    public SubscriptionController(SubscriptionRepository subscriptions, CustomerRepository customers,
                                  PlanRepository plans) {
        this.subscriptions = subscriptions;
        this.customers = customers;
        this.plans = plans;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SubscriptionResponse create(@Valid @RequestBody CreateSubscriptionRequest request) {
        if (request.endDate() != null && request.endDate().isBefore(request.startDate())) {
            throw new BadRequestException("endDate must not be before startDate");
        }
        if (!customers.existsById(request.customerId())) {
            throw new BadRequestException("unknown customer");
        }
        if (!plans.existsById(request.planId())) {
            throw new BadRequestException("unknown plan");
        }
        return SubscriptionResponse.of(subscriptions.saveAndFlush(new Subscription(
                request.customerId(), request.planId(), request.startDate(), request.endDate())));
    }
}
