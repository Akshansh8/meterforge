package dev.meterforge.subscription;

import dev.meterforge.common.BadRequestException;
import dev.meterforge.customer.CustomerRepository;
import dev.meterforge.plan.PlanRepository;
import dev.meterforge.subscription.SubscriptionDtos.CreateSubscriptionRequest;
import dev.meterforge.subscription.SubscriptionDtos.SubscriptionResponse;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SubscriptionService {

    private final SubscriptionRepository subscriptions;
    private final CustomerRepository customers;
    private final PlanRepository plans;

    public SubscriptionService(SubscriptionRepository subscriptions, CustomerRepository customers,
                               PlanRepository plans) {
        this.subscriptions = subscriptions;
        this.customers = customers;
        this.plans = plans;
    }

    @Transactional
    public SubscriptionResponse create(CreateSubscriptionRequest request) {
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
