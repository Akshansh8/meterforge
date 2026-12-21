package dev.meterforge.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** The API contract for usage events. */
public final class EventDtos {

    /** Upper bound for POST /events/batch. */
    public static final int MAX_BATCH_SIZE = 100;

    private EventDtos() {
    }

    public record EventRequest(
            @NotBlank @Size(max = 128) String eventId,
            @NotNull UUID customerId,
            @NotNull UUID meterId,
            @NotNull @Positive Long quantity,
            @NotNull Instant occurredAt) {
    }

    public record BatchRequest(
            @NotEmpty @Size(max = MAX_BATCH_SIZE) List<@Valid @NotNull EventRequest> events) {
    }

    /** ACCEPTED: stored by this request. DUPLICATE: an event with this eventId already existed. */
    public enum Status {
        ACCEPTED,
        DUPLICATE
    }

    public record EventResponse(String eventId, Status status) {
    }

    /** One result per input event, in input order. */
    public record BatchResponse(List<EventResponse> results, long accepted, long duplicates) {
    }
}
