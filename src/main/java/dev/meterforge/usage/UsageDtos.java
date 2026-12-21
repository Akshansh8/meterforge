package dev.meterforge.usage;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The API contract for usage queries. */
public final class UsageDtos {

    private UsageDtos() {
    }

    public record MeterUsage(UUID meterId, String meterCode, String unit, long totalQuantity, long eventCount) {
    }

    /** Usage for the half-open event-time range [from, to), in UTC. Meters with no usage are omitted. */
    public record UsageResponse(UUID customerId, Instant from, Instant to, List<MeterUsage> meters) {
    }
}
