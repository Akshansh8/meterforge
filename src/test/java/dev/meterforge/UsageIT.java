package dev.meterforge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UsageIT extends AbstractIntegrationTest {

    private static final String JAN_START = "2027-01-01T00:00:00Z";
    private static final String FEB_START = "2027-02-01T00:00:00Z";

    private String customerId;
    private String apiCalls;
    private String storage;

    @BeforeEach
    void setUp() {
        customerId = createCustomer();
        apiCalls = createMeter();
        storage = createMeter();
    }

    @Test
    void usageIsSummedPerMeter() {
        sendEvent(customerId, apiCalls, 10, "2027-01-05T10:00:00Z");
        sendEvent(customerId, apiCalls, 5, "2027-01-20T10:00:00Z");
        sendEvent(customerId, storage, 7, "2027-01-10T10:00:00Z");

        var body = usage(customerId, JAN_START, FEB_START).body();

        assertThat(body).contains("\"meterId\":\"" + apiCalls + "\"").contains("\"totalQuantity\":15")
                .contains("\"eventCount\":2");
        assertThat(body).contains("\"meterId\":\"" + storage + "\"").contains("\"totalQuantity\":7")
                .contains("\"eventCount\":1");
    }

    @Test
    void otherCustomersAndOtherPeriodsAreExcluded() {
        String other = createCustomer();
        sendEvent(customerId, apiCalls, 10, "2027-01-15T00:00:00Z");
        sendEvent(other, apiCalls, 999, "2027-01-15T00:00:00Z");
        sendEvent(customerId, apiCalls, 888, "2027-02-15T00:00:00Z");
        sendEvent(customerId, apiCalls, 777, "2026-12-15T00:00:00Z");

        var body = usage(customerId, JAN_START, FEB_START).body();

        assertThat(body).contains("\"totalQuantity\":10").contains("\"eventCount\":1");
    }

    @Test
    void rangeIsHalfOpenFromInclusiveToExclusive() {
        sendEvent(customerId, apiCalls, 1, "2027-01-01T00:00:00Z");          // exactly at from: included
        sendEvent(customerId, apiCalls, 10, "2027-01-31T23:59:59.999Z");     // last millisecond: included
        sendEvent(customerId, apiCalls, 100, "2027-02-01T00:00:00Z");        // exactly at to: excluded

        var january = usage(customerId, JAN_START, FEB_START).body();
        var february = usage(customerId, FEB_START, "2027-03-01T00:00:00Z").body();

        assertThat(january).contains("\"totalQuantity\":11").contains("\"eventCount\":2");
        assertThat(february).contains("\"totalQuantity\":100").contains("\"eventCount\":1");
    }

    @Test
    void lateEventIsCountedInThePeriodItBelongsTo() {
        // occurredAt is in November 2026 but the event is received now, long afterwards.
        sendEvent(customerId, apiCalls, 40, "2026-11-30T23:00:00Z");

        var november = usage(customerId, "2026-11-01T00:00:00Z", "2026-12-01T00:00:00Z").body();
        var december = usage(customerId, "2026-12-01T00:00:00Z", "2027-01-01T00:00:00Z").body();

        assertThat(november).contains("\"totalQuantity\":40");
        assertThat(december).contains("\"meters\":[]");
    }

    @Test
    void duplicateEventsAreNotCountedTwice() {
        String eventId = unique("dup");
        sendEvent(eventId, customerId, apiCalls, 25, "2027-01-10T00:00:00Z");
        sendEvent(eventId, customerId, apiCalls, 25, "2027-01-10T00:00:00Z");
        sendEvent(eventId, customerId, apiCalls, 25, "2027-01-10T00:00:00Z");

        var body = usage(customerId, JAN_START, FEB_START).body();

        assertThat(body).contains("\"totalQuantity\":25").contains("\"eventCount\":1");
    }

    @Test
    void periodWithNoUsageReturnsAnEmptyList() {
        var response = usage(customerId, JAN_START, FEB_START);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"meters\":[]");
    }

    @Test
    void boundsAreInstantsSoOffsetsAreConvertedToUtc() {
        sendEvent(customerId, apiCalls, 5, "2027-01-01T00:00:00Z");

        // 05:30 at +05:30 is exactly 00:00 UTC, so this range starts at the same instant as JAN_START.
        var response = get("/customers/" + customerId + "/usage?from=2027-01-01T05:30:00%2B05:30&to=" + FEB_START);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"totalQuantity\":5");
    }

    @Test
    void invalidRequestsAreRejected() {
        assertThat(usage(customerId, FEB_START, JAN_START).statusCode()).as("from after to").isEqualTo(400);
        assertThat(usage(customerId, JAN_START, JAN_START).statusCode()).as("empty range").isEqualTo(400);
        assertThat(get("/customers/" + customerId + "/usage?to=" + FEB_START).statusCode())
                .as("missing from").isEqualTo(400);
        assertThat(get("/customers/" + customerId + "/usage?from=" + JAN_START).statusCode())
                .as("missing to").isEqualTo(400);
        assertThat(get("/customers/" + customerId + "/usage?from=last-week&to=" + FEB_START).statusCode())
                .as("bad timestamp").isEqualTo(400);
    }

    @Test
    void unknownCustomerIsNotFound() {
        assertThat(usage(UUID.randomUUID().toString(), JAN_START, FEB_START).statusCode()).isEqualTo(404);
    }

    // ---- helpers

    private java.net.http.HttpResponse<String> usage(String customer, String from, String to) {
        return get("/customers/" + customer + "/usage?from=" + from + "&to=" + to);
    }

    private void sendEvent(String customer, String meter, long quantity, String occurredAt) {
        sendEvent(unique("e"), customer, meter, quantity, occurredAt);
    }

    private void sendEvent(String eventId, String customer, String meter, long quantity, String occurredAt) {
        var response = post("/events", "{\"eventId\":\"" + eventId + "\",\"customerId\":\"" + customer
                + "\",\"meterId\":\"" + meter + "\",\"quantity\":" + quantity + ",\"occurredAt\":\"" + occurredAt + "\"}");
        assertThat(response.statusCode()).isIn(200, 201);
    }
}
