package dev.meterforge.event;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import dev.meterforge.common.BadRequestException;
import dev.meterforge.customer.CustomerRepository;
import dev.meterforge.event.EventDtos.BatchRequest;
import dev.meterforge.event.EventDtos.BatchResponse;
import dev.meterforge.event.EventDtos.EventRequest;
import dev.meterforge.event.EventDtos.EventResponse;
import dev.meterforge.event.EventDtos.Status;
import dev.meterforge.meter.MeterRepository;

import org.springframework.stereotype.Service;

/**
 * Validates events and hands each one to {@link UsageEventWriter}.
 * Deliberately not @Transactional: how a batch maps onto transactions is part of the idempotency design
 * and lives in the writer (see its documentation).
 */
@Service
public class EventService {

    private final UsageEventWriter writer;
    private final CustomerRepository customers;
    private final MeterRepository meters;

    public EventService(UsageEventWriter writer, CustomerRepository customers, MeterRepository meters) {
        this.writer = writer;
        this.customers = customers;
        this.meters = meters;
    }

    public EventResponse ingest(EventRequest request) {
        requireKnownReferences(List.of(request));
        return store(request);
    }

    /** All events are validated before any is stored: a bad event rejects the whole batch. */
    public BatchResponse ingestBatch(BatchRequest request) {
        requireKnownReferences(request.events());

        List<EventResponse> results = new ArrayList<>();
        for (EventRequest event : request.events()) {
            results.add(store(event));
        }
        long accepted = results.stream().filter(r -> r.status() == Status.ACCEPTED).count();
        return new BatchResponse(results, accepted, results.size() - accepted);
    }

    private EventResponse store(EventRequest request) {
        UsageEvent event = new UsageEvent(request.eventId(), request.customerId(), request.meterId(),
                request.quantity(), request.occurredAt());
        boolean stored = writer.insertIfAbsent(event);
        return new EventResponse(request.eventId(), stored ? Status.ACCEPTED : Status.DUPLICATE);
    }

    private void requireKnownReferences(List<EventRequest> events) {
        Set<UUID> customerIds = events.stream().map(EventRequest::customerId).collect(Collectors.toCollection(HashSet::new));
        Set<UUID> meterIds = events.stream().map(EventRequest::meterId).collect(Collectors.toCollection(HashSet::new));
        if (customers.findAllById(customerIds).size() != customerIds.size()) {
            throw new BadRequestException("unknown customer");
        }
        if (meters.findAllById(meterIds).size() != meterIds.size()) {
            throw new BadRequestException("unknown meter");
        }
    }
}
