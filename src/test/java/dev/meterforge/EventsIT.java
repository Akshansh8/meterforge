package dev.meterforge;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Specification for event ingestion. The tests in the "validation" section pass on their own; the
 * "idempotency" section is the spec for UsageEventWriter and fails until that is implemented.
 */
class EventsIT extends AbstractIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    private String customerId;
    private String meterId;

    @BeforeEach
    void setUp() {
        customerId = createCustomer();
        meterId = createMeter();
    }

    // ---- validation (passes without the idempotency code)

    @Test
    void invalidEventFieldsAreRejected() {
        assertThat(post("/events", event("", 5)).statusCode()).as("blank eventId").isEqualTo(400);
        assertThat(post("/events", event(unique("e"), 0)).statusCode()).as("zero quantity").isEqualTo(400);
        assertThat(post("/events", event(unique("e"), -3)).statusCode()).as("negative quantity").isEqualTo(400);
        assertThat(post("/events", event("x".repeat(129), 5)).statusCode()).as("eventId too long").isEqualTo(400);
        assertThat(post("/events", "{}").statusCode()).as("empty body").isEqualTo(400);
        assertThat(post("/events", event(unique("e"), 5).replace("2027-01-15T10:00:00Z", "yesterday")).statusCode())
                .as("bad timestamp").isEqualTo(400);
    }

    @Test
    void unknownCustomerOrMeterIsRejected() {
        var unknownCustomer = post("/events", event(unique("e"), UUID.randomUUID().toString(), meterId, 5));
        var unknownMeter = post("/events", event(unique("e"), customerId, UUID.randomUUID().toString(), 5));

        assertThat(unknownCustomer.statusCode()).isEqualTo(400);
        assertThat(unknownCustomer.body()).contains("unknown customer");
        assertThat(unknownMeter.statusCode()).isEqualTo(400);
        assertThat(unknownMeter.body()).contains("unknown meter");
    }

    @Test
    void emptyOrOversizedBatchIsRejected() {
        assertThat(post("/events/batch", "{\"events\":[]}").statusCode()).as("empty").isEqualTo(400);

        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            tooMany.add(event(unique("e"), 1));
        }
        assertThat(post("/events/batch", batch(tooMany)).statusCode()).as("101 events").isEqualTo(400);
    }

    @Test
    void batchWithOneInvalidEventStoresNothing() {
        String good = event(unique("good"), 5);
        String bad = event(unique("bad"), 0);

        var response = post("/events/batch", batch(List.of(good, bad)));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(storedCount()).isZero();
    }

    // ---- idempotency (spec for UsageEventWriter; fails until implemented)

    @Test
    void newEventIsAcceptedAndStoredOnce() {
        var response = post("/events", event(unique("e"), 500));

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.body()).contains("\"status\":\"ACCEPTED\"");
        assertThat(storedCount()).isEqualTo(1);
    }

    @Test
    void sameEventTwiceIsCountedOnce() {
        String body = event(unique("e"), 500);

        var first = post("/events", body);
        var second = post("/events", body);

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(second.body()).contains("\"status\":\"DUPLICATE\"");
        assertThat(storedCount()).isEqualTo(1);
        assertThat(storedQuantity()).isEqualTo(500);
    }

    @Test
    void sameEventSent100TimesChangesUsageOnce() {
        String body = event(unique("e"), 7);

        for (int i = 0; i < 100; i++) {
            assertThat(post("/events", body).statusCode()).isIn(200, 201);
        }

        assertThat(storedCount()).isEqualTo(1);
        assertThat(storedQuantity()).isEqualTo(7);
    }

    @Test
    void sameEventSentConcurrentlyIsStoredExactlyOnce() throws Exception {
        String body = event(unique("race"), 3);
        int threads = 50;
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<HttpResponse<String>>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<HttpResponse<String>> task = () -> {
                    ready.countDown();
                    go.await();
                    return post("/events", body);
                };
                futures.add(pool.submit(task));
            }
            ready.await();
            go.countDown();

            int created = 0;
            int duplicates = 0;
            for (Future<HttpResponse<String>> f : futures) {
                int status = status(f);
                if (status == 201) {
                    created++;
                } else if (status == 200) {
                    duplicates++;
                } else {
                    throw new AssertionError("unexpected status " + status);
                }
            }
            assertThat(created).as("requests that stored the event").isEqualTo(1);
            assertThat(duplicates).isEqualTo(threads - 1);
            assertThat(storedCount()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void batchReportsEachEventAndSkipsDuplicates() {
        String alreadyStored = event(unique("old"), 1);
        assertThat(post("/events", alreadyStored).statusCode()).isEqualTo(201);

        String fresh = event(unique("new"), 2);
        var response = post("/events/batch", batch(List.of(alreadyStored, fresh, fresh)));

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"accepted\":1").contains("\"duplicates\":2");
        assertThat(storedCount()).isEqualTo(2);
    }

    // ---- helpers

    private String event(String eventId, long quantity) {
        return event(eventId, customerId, meterId, quantity);
    }

    private static String event(String eventId, String customer, String meter, long quantity) {
        return "{\"eventId\":\"" + eventId + "\",\"customerId\":\"" + customer + "\",\"meterId\":\"" + meter
                + "\",\"quantity\":" + quantity + ",\"occurredAt\":\"2027-01-15T10:00:00Z\"}";
    }

    private static String batch(List<String> events) {
        return "{\"events\":[" + String.join(",", events) + "]}";
    }

    private long storedCount() {
        return jdbc.queryForObject("select count(*) from usage_events where customer_id = ?", Long.class,
                UUID.fromString(customerId));
    }

    private long storedQuantity() {
        return jdbc.queryForObject("select coalesce(sum(quantity), 0) from usage_events where customer_id = ?",
                Long.class, UUID.fromString(customerId));
    }

    private static int status(Future<HttpResponse<String>> future) throws InterruptedException, ExecutionException {
        return future.get().statusCode();
    }
}
