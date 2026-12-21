package dev.meterforge.event;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** "Customer C used Q units of meter M at time T", identified by a client-supplied eventId. */
@Entity
@Table(name = "usage_events")
public class UsageEvent {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false, unique = true, updatable = false)
    private String eventId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "meter_id", nullable = false, updatable = false)
    private UUID meterId;

    @Column(nullable = false, updatable = false)
    private long quantity;

    /** When the usage happened (event time), as reported by the client. */
    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    /** When MeterForge received it (processing time). */
    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    protected UsageEvent() {
    }

    public UsageEvent(String eventId, UUID customerId, UUID meterId, long quantity, Instant occurredAt) {
        this.id = UUID.randomUUID();
        this.eventId = eventId;
        this.customerId = customerId;
        this.meterId = meterId;
        this.quantity = quantity;
        this.occurredAt = occurredAt;
        this.receivedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getEventId() {
        return eventId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getMeterId() {
        return meterId;
    }

    public long getQuantity() {
        return quantity;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }
}
