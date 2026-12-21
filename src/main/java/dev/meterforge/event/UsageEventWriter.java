package dev.meterforge.event;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The idempotency core: stores a usage event exactly once, however often or concurrently it arrives.
 *
 * <p>The guarantee comes from the database's UNIQUE(event_id) index, not from application code.
 * A "check whether it exists, then insert" sequence is wrong because two requests can both see
 * "absent" and both insert. Here the existence check and the insert are one statement
 * ({@code INSERT ... ON CONFLICT (event_id) DO NOTHING}); Postgres serialises concurrent attempts on
 * the same key, so exactly one inserts and the rest affect zero rows.
 *
 * <p>A duplicate is an ordinary outcome, not an error: it returns {@code false} and nothing is thrown.
 * That matters because in Postgres a failed statement aborts the surrounding transaction; using
 * ON CONFLICT means a duplicate inside a batch cannot poison the events after it.
 *
 * <p>The unit of atomicity is a single event: each call is its own transaction. A batch is therefore
 * not all-or-nothing, but retrying a whole batch is always safe because already-stored events come back
 * as duplicates. First write wins: a repeat of an eventId with a different payload is reported as a
 * duplicate and the stored values are kept (see DECISIONS.md 009).
 */
@Component
public class UsageEventWriter {

    private final UsageEventRepository repository;

    public UsageEventWriter(UsageEventRepository repository) {
        this.repository = repository;
    }

    /** @return true if this call stored the event, false if an event with that eventId already existed */
    @Transactional
    public boolean insertIfAbsent(UsageEvent event) {
        int inserted = repository.insertIfAbsent(event.getId(), event.getEventId(), event.getCustomerId(),
                event.getMeterId(), event.getQuantity(), event.getOccurredAt(), event.getReceivedAt());
        return inserted == 1;
    }
}
