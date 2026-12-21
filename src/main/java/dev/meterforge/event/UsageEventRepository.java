package dev.meterforge.event;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UsageEventRepository extends JpaRepository<UsageEvent, UUID> {

    /**
     * Inserts the event unless one with the same event_id exists, in one atomic statement.
     * Returns the number of rows inserted: 1 if stored, 0 if the event_id was already present.
     * Concurrent callers with the same event_id are serialised by the unique index: exactly one inserts.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            insert into usage_events (id, event_id, customer_id, meter_id, quantity, occurred_at, received_at)
            values (:id, :eventId, :customerId, :meterId, :quantity, :occurredAt, :receivedAt)
            on conflict (event_id) do nothing
            """)
    int insertIfAbsent(@Param("id") UUID id,
                       @Param("eventId") String eventId,
                       @Param("customerId") UUID customerId,
                       @Param("meterId") UUID meterId,
                       @Param("quantity") long quantity,
                       @Param("occurredAt") Instant occurredAt,
                       @Param("receivedAt") Instant receivedAt);
}
