package dev.meterforge.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UsageEventRepository extends JpaRepository<UsageEvent, UUID> {

    /** Total usage of one customer per meter for the half-open event-time range [from, to). */
    @Query(nativeQuery = true, value = """
            select e.meter_id as meterId, m.code as meterCode, m.unit as unit,
                   cast(sum(e.quantity) as bigint) as totalQuantity, count(*) as eventCount
            from usage_events e
            join meters m on m.id = e.meter_id
            where e.customer_id = :customerId
              and e.occurred_at >= :from
              and e.occurred_at < :to
            group by e.meter_id, m.code, m.unit
            order by m.code
            """)
    List<MeterUsageRow> usageByMeter(@Param("customerId") UUID customerId,
                                     @Param("from") Instant from,
                                     @Param("to") Instant to);

    /** One row of the per-meter aggregation. */
    interface MeterUsageRow {
        UUID getMeterId();

        String getMeterCode();

        String getUnit();

        long getTotalQuantity();

        long getEventCount();
    }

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
