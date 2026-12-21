package dev.meterforge.event;

import org.springframework.stereotype.Component;

/**
 * THE IDEMPOTENCY CORE. Written by the project owner (plan, week 3; rule 1).
 *
 * <p>Contract for {@link #insertIfAbsent}: persist the event so that, however many times and however
 * concurrently the same {@code eventId} arrives, exactly one row exists afterwards.
 * Return {@code true} if this call stored the event, {@code false} if an event with that eventId
 * already existed. It must never throw because of a duplicate, and it must stay correct when many
 * requests carry the same eventId at the same moment.
 *
 * <p>Things to decide and write down in DECISIONS.md (these are the interview talking points):
 * <ul>
 *   <li>How the database's UNIQUE(event_id) constraint is used, and why that beats "check if it exists first".</li>
 *   <li>What happens to the surrounding transaction when a duplicate is hit. In Postgres a failed
 *       statement aborts the whole transaction, which matters for batches.</li>
 *   <li>Whether one event or one whole batch is the unit of atomicity. This class is a separate bean
 *       so transaction annotations on its methods take effect.</li>
 *   <li>Same eventId arriving with a different payload (quantity, customer, time): is it a duplicate,
 *       or a conflict worth reporting? The tests currently do not cover this.</li>
 * </ul>
 *
 * <p>The behaviour is specified by EventsIT; its duplicate and concurrency tests fail until this works.
 */
@Component
public class UsageEventWriter {

    private final UsageEventRepository repository;

    public UsageEventWriter(UsageEventRepository repository) {
        this.repository = repository;
    }

    public boolean insertIfAbsent(UsageEvent event) {
        throw new UnsupportedOperationException("TODO (owner): idempotent insert, see class documentation");
    }
}
