package dev.meterforge.usage;

import java.time.Instant;
import java.util.UUID;

import dev.meterforge.common.BadRequestException;
import dev.meterforge.common.NotFoundException;
import dev.meterforge.customer.CustomerRepository;
import dev.meterforge.event.UsageEventRepository;
import dev.meterforge.usage.UsageDtos.MeterUsage;
import dev.meterforge.usage.UsageDtos.UsageResponse;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Usage is always attributed by event time (occurred_at), never by when it was received, so a late event
 * lands in the period it belongs to. See DECISIONS.md 010.
 */
@Service
public class UsageService {

    private final UsageEventRepository events;
    private final CustomerRepository customers;

    public UsageService(UsageEventRepository events, CustomerRepository customers) {
        this.events = events;
        this.customers = customers;
    }

    @Transactional(readOnly = true)
    public UsageResponse usage(UUID customerId, Instant from, Instant to) {
        if (!from.isBefore(to)) {
            throw new BadRequestException("from must be before to");
        }
        if (!customers.existsById(customerId)) {
            throw new NotFoundException("customer not found");
        }
        var meters = events.usageByMeter(customerId, from, to).stream()
                .map(r -> new MeterUsage(r.getMeterId(), r.getMeterCode(), r.getUnit(),
                        r.getTotalQuantity(), r.getEventCount()))
                .toList();
        return new UsageResponse(customerId, from, to, meters);
    }
}
