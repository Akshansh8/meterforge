package dev.meterforge;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class InvoicesIT extends AbstractIntegrationTest {

    private static final String MARCH = "2025-03";
    private static final String APRIL = "2025-04";
    private static final String MAY = "2025-05";

    @Autowired
    JdbcTemplate jdbc;

    // ---- pricing

    @Test
    void usageIsPricedPerMeterWithGraduatedTiers() {
        String customer = createCustomer();
        String calls = createMeter();
        String storage = createMeter();
        subscribe(customer, createPlan("INR",
                tier(calls, 0, 1000, 0), tier(calls, 1000, null, 10), tier(storage, 0, null, 3)), "2025-01-01", null);
        sendEvent(customer, calls, 900, "2025-03-05T10:00:00Z");
        sendEvent(customer, calls, 600, "2025-03-20T10:00:00Z");   // 1500 in total: 1000 free + 500 * 10
        sendEvent(customer, storage, 7, "2025-03-21T10:00:00Z");   // 7 * 3

        var response = generate(customer, MARCH);

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.body()).contains("\"currency\":\"INR\"").contains("\"totalMinor\":5021")
                .contains("\"periodStart\":\"2025-03-01\"").contains("\"periodEnd\":\"2025-04-01\"");
        assertThat(lineAmount(response.body(), calls, "USAGE")).isEqualTo(5000);
        assertThat(lineAmount(response.body(), storage, "USAGE")).isEqualTo(21);
    }

    @Test
    void theTierBoundaryIsExactlyWhereThePlanSays() {
        String calls = createMeter();
        String plan = createPlan("INR", tier(calls, 0, 1000, 0), tier(calls, 1000, null, 10));

        assertThat(invoiceTotalFor(plan, calls, 1000)).as("1000 units are all free").isEqualTo(0);
        assertThat(invoiceTotalFor(plan, calls, 1001)).as("the 1001st unit costs 10").isEqualTo(10);
    }

    @Test
    void eventsAreAssignedToTheMonthOfTheirEventTimeAtTheExactBoundary() {
        String customer = createCustomer();
        String calls = createMeter();
        subscribe(customer, createPlan("INR", tier(calls, 0, null, 1)), "2025-01-01", null);
        sendEvent(customer, calls, 5, "2025-03-31T23:59:59.999Z");  // March
        sendEvent(customer, calls, 70, "2025-04-01T00:00:00Z");     // April

        assertThat(generate(customer, MARCH).body()).contains("\"totalMinor\":5");
        assertThat(generate(customer, APRIL).body()).contains("\"totalMinor\":70");
    }

    @Test
    void aMonthWithNoUsageGivesAnInvoiceOfZeroWithNoLines() {
        String customer = createCustomer();
        subscribe(customer, createPlan("INR", tier(createMeter(), 0, null, 1)), "2025-01-01", null);

        var response = generate(customer, MARCH);

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(response.body()).contains("\"totalMinor\":0").contains("\"lines\":[]");
    }

    @Test
    void amountsTooLargeToRepresentAreRefusedNotWrapped() {
        String customer = createCustomer();
        String calls = createMeter();
        subscribe(customer, createPlan("INR", tier(calls, 0, null, 4_000_000_000_000L)), "2025-01-01", null);
        sendEvent(customer, calls, 3_000_000, "2025-03-05T00:00:00Z");

        var response = generate(customer, MARCH);

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(response.body()).contains("too large");
        assertThat(count("select count(*) from invoices where customer_id = ?::uuid", customer)).isZero();
    }

    @Test
    void usageOfAMeterThePlanDoesNotPriceBlocksTheInvoice() {
        String customer = createCustomer();
        String priced = createMeter();
        String unpriced = createMeter();
        subscribe(customer, createPlan("INR", tier(priced, 0, null, 1)), "2025-01-01", null);
        sendEvent(customer, unpriced, 5, "2025-03-05T00:00:00Z");

        var response = generate(customer, MARCH);

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(response.body()).contains("no pricing for meter");
        assertThat(count("select count(*) from invoices where customer_id = ?::uuid", customer)).isZero();
    }

    // ---- re-running

    @Test
    void generatingTwiceReturnsTheSameInvoiceAndStoresOne() {
        String customer = createCustomer();
        String calls = createMeter();
        subscribe(customer, createPlan("INR", tier(calls, 0, null, 2)), "2025-01-01", null);
        sendEvent(customer, calls, 10, "2025-03-05T00:00:00Z");

        var first = generate(customer, MARCH);
        sendEvent(customer, calls, 99, "2025-03-06T00:00:00Z"); // arrives after the invoice exists
        var second = generate(customer, MARCH);

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(idOf(second.body())).isEqualTo(idOf(first.body()));
        assertThat(second.body()).as("an existing invoice is never rewritten").contains("\"totalMinor\":20");
        assertThat(count("select count(*) from invoices where customer_id = ?::uuid", customer)).isEqualTo(1);
        assertThat(count("select count(*) from invoice_lines l join invoices i on i.id = l.invoice_id "
                + "where i.customer_id = ?::uuid", customer)).isEqualTo(1);
    }

    @Test
    void concurrentGenerationCreatesExactlyOneInvoice() throws Exception {
        String customer = createCustomer();
        String calls = createMeter();
        subscribe(customer, createPlan("INR", tier(calls, 0, null, 2)), "2025-01-01", null);
        sendEvent(customer, calls, 10, "2025-03-05T00:00:00Z");

        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Callable<HttpResponse<String>> task = () -> {
                go.await();
                return generate(customer, MARCH);
            };
            futures.add(pool.submit(task));
        }
        go.countDown();
        List<HttpResponse<String>> responses = new ArrayList<>();
        for (var f : futures) {
            responses.add(f.get());
        }
        pool.shutdown();

        assertThat(responses).extracting(HttpResponse::statusCode).containsOnly(200, 201);
        assertThat(responses.stream().filter(r -> r.statusCode() == 201).count()).isEqualTo(1);
        assertThat(responses.stream().map(r -> idOf(r.body())).distinct().count()).isEqualTo(1);
        assertThat(count("select count(*) from invoices where customer_id = ?::uuid", customer)).isEqualTo(1);
        assertThat(count("select count(*) from invoice_lines l join invoices i on i.id = l.invoice_id "
                + "where i.customer_id = ?::uuid", customer)).as("no duplicate lines from losing runs").isEqualTo(1);
    }

    // ---- late events

    @Test
    void lateUsageIsBilledAsAnAdjustmentOnTheNextInvoiceAndNeverChangesTheOldOne() {
        String customer = createCustomer();
        String calls = createMeter();
        subscribe(customer, createPlan("INR", tier(calls, 0, 1000, 0), tier(calls, 1000, null, 10)),
                "2025-01-01", null);
        sendEvent(customer, calls, 900, "2025-03-10T00:00:00Z");
        var march = generate(customer, MARCH);
        assertThat(march.body()).contains("\"totalMinor\":0");

        // 300 more March units arrive in April: March's true usage is 1200 = 200 paid units = 2000.
        sendEvent(customer, calls, 300, "2025-03-15T00:00:00Z");
        sendEvent(customer, calls, 50, "2025-04-10T00:00:00Z");
        var april = generate(customer, APRIL);

        assertThat(april.statusCode()).isEqualTo(201);
        assertThat(lineAmount(april.body(), calls, "USAGE")).isEqualTo(0);
        assertThat(lineAmount(april.body(), calls, "ADJUSTMENT")).isEqualTo(2000);
        assertThat(april.body()).contains("\"kind\":\"ADJUSTMENT\",\"usagePeriodStart\":\"2025-03-01\",\"quantity\":300");
        assertThat(april.body()).contains("\"totalMinor\":2000");
        assertThat(get("/invoices/" + idOf(march.body())).body()).as("March is untouched")
                .contains("\"totalMinor\":0").doesNotContain("ADJUSTMENT");

        // Regenerating April changes nothing, and a second late March event is billed only once, in May.
        assertThat(idOf(generate(customer, APRIL).body())).isEqualTo(idOf(april.body()));
        sendEvent(customer, calls, 100, "2025-03-20T00:00:00Z");
        var may = generate(customer, MAY);

        assertThat(lineAmount(may.body(), calls, "ADJUSTMENT")).as("only the new 100 units").isEqualTo(1000);
        assertThat(count("select count(*) from invoice_lines l join invoices i on i.id = l.invoice_id "
                + "where i.customer_id = ?::uuid and l.kind = 'ADJUSTMENT'", customer)).isEqualTo(2);
        long billedForMarch = jdbc.queryForObject("select coalesce(sum(l.amount_minor), 0) from invoice_lines l "
                + "join invoices i on i.id = l.invoice_id where i.customer_id = ?::uuid "
                + "and l.usage_period_start = date '2025-03-01'", Long.class, UUID.fromString(customer));
        assertThat(billedForMarch).as("March's lines add up to the price of its true total of 1300").isEqualTo(3000);
    }

    @Test
    void lateUsageIsAdjustedOnceEvenWhenTwoLaterMonthsAreInvoicedConcurrently() throws Exception {
        int customers = 10;
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < customers; i++) {
            String customer = createCustomer();
            String calls = createMeter();
            subscribe(customer, createPlan("INR", tier(calls, 0, null, 1)), "2025-01-01", null);
            sendEvent(customer, calls, 10, "2025-01-10T00:00:00Z");
            generate(customer, "2025-01");
            sendEvent(customer, calls, 5, "2025-01-20T00:00:00Z"); // late January usage
            ids.add(customer);
        }

        ExecutorService pool = Executors.newFixedThreadPool(2 * customers);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();
        for (String customer : ids) {
            for (String period : List.of("2025-02", "2025-03")) {
                futures.add(pool.submit(() -> {
                    go.await();
                    return generate(customer, period);
                }));
            }
        }
        go.countDown();
        for (var f : futures) {
            assertThat(f.get().statusCode()).isEqualTo(201);
        }
        pool.shutdown();

        for (String customer : ids) {
            assertThat(count("select count(*) from invoice_lines l join invoices i on i.id = l.invoice_id "
                    + "where i.customer_id = ?::uuid and l.kind = 'ADJUSTMENT'", customer))
                    .as("the late January units are billed on exactly one of February and March").isEqualTo(1);
        }
    }

    @Test
    void anInvoiceForALaterMonthCanBeGeneratedFirst() {
        String customer = createCustomer();
        String calls = createMeter();
        subscribe(customer, createPlan("INR", tier(calls, 0, null, 1)), "2025-01-01", null);
        sendEvent(customer, calls, 4, "2025-03-10T00:00:00Z");
        sendEvent(customer, calls, 6, "2025-04-10T00:00:00Z");

        var april = generate(customer, APRIL);
        var march = generate(customer, MARCH);

        assertThat(april.body()).contains("\"totalMinor\":6").doesNotContain("ADJUSTMENT");
        assertThat(march.body()).contains("\"totalMinor\":4");
    }

    // ---- validation and lookups

    @Test
    void aMonthThatHasNotEndedCannotBeInvoiced() {
        String customer = createCustomer();
        subscribe(customer, createPlan("INR", tier(createMeter(), 0, null, 1)), "2025-01-01", null);

        var response = generate(customer, YearMonth.now(ZoneOffset.UTC).toString());

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("has not ended");
    }

    @Test
    void badRequestsAreRejectedWithTheRightStatus() {
        String withoutSubscription = createCustomer();

        assertThat(generate(withoutSubscription, MARCH).statusCode()).as("no subscription").isEqualTo(409);
        assertThat(generate(UUID.randomUUID().toString(), MARCH).statusCode()).as("unknown customer").isEqualTo(404);
        assertThat(generate(withoutSubscription, "2025-13").statusCode()).as("bad month").isEqualTo(400);
        assertThat(generate(withoutSubscription, "March").statusCode()).as("bad format").isEqualTo(400);
        assertThat(post("/invoices", "{}").statusCode()).as("missing fields").isEqualTo(400);
        assertThat(get("/invoices/" + UUID.randomUUID()).statusCode()).as("unknown invoice").isEqualTo(404);
        assertThat(get("/customers/" + UUID.randomUUID() + "/invoices").statusCode()).isEqualTo(404);
    }

    @Test
    void aSubscriptionThatEndedMidMonthStillBillsThatMonth() {
        String customer = createCustomer();
        String calls = createMeter();
        subscribe(customer, createPlan("USD", tier(calls, 0, null, 5)), "2025-01-01", "2025-03-10");
        sendEvent(customer, calls, 3, "2025-03-05T00:00:00Z");

        var march = generate(customer, MARCH);

        assertThat(march.body()).contains("\"currency\":\"USD\"").contains("\"totalMinor\":15");
        assertThat(generate(customer, APRIL).statusCode()).as("no subscription in April").isEqualTo(409);
    }

    @Test
    void invoicesCanBeFetchedAndListedNewestFirst() {
        String customer = createCustomer();
        subscribe(customer, createPlan("INR", tier(createMeter(), 0, null, 1)), "2025-01-01", null);
        var march = generate(customer, MARCH);
        var april = generate(customer, APRIL);

        var fetched = get("/invoices/" + idOf(march.body()));
        var list = get("/customers/" + customer + "/invoices").body();

        assertThat(fetched.statusCode()).isEqualTo(200);
        assertThat(list.indexOf(idOf(april.body()))).isLessThan(list.indexOf(idOf(march.body())));
    }

    // ---- the job

    @Test
    void theJobInvoicesEveryCustomerAndReportsFailuresWithoutStoppingAndIsSafeToRepeat() {
        String calls = createMeter();
        String unpriced = createMeter();
        String plan = createPlan("INR", tier(calls, 0, null, 2));
        String okCustomer = createCustomer();
        String quietCustomer = createCustomer();
        String brokenCustomer = createCustomer();
        for (String c : List.of(okCustomer, quietCustomer, brokenCustomer)) {
            subscribe(c, plan, "2024-06-01", "2024-06-30");
        }
        sendEvent(okCustomer, calls, 10, "2024-06-10T00:00:00Z");
        sendEvent(brokenCustomer, unpriced, 1, "2024-06-10T00:00:00Z");

        var first = post("/invoice-runs", "{\"period\":\"2024-06\"}");
        var second = post("/invoice-runs", "{\"period\":\"2024-06\"}");

        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(runItem(first.body(), okCustomer)).contains("\"status\":\"CREATED\"");
        assertThat(runItem(first.body(), quietCustomer)).contains("\"status\":\"CREATED\"");
        assertThat(runItem(first.body(), brokenCustomer)).contains("\"status\":\"FAILED\"").contains("no pricing");
        assertThat(runItem(second.body(), okCustomer)).contains("\"status\":\"EXISTING\"");
        assertThat(runItem(second.body(), quietCustomer)).contains("\"status\":\"EXISTING\"");
        assertThat(runItem(second.body(), brokenCustomer)).contains("\"status\":\"FAILED\"");
        for (String c : List.of(okCustomer, quietCustomer)) {
            assertThat(count("select count(*) from invoices where customer_id = ?::uuid", c)).isEqualTo(1);
        }
        assertThat(count("select count(*) from invoices where customer_id = ?::uuid", brokenCustomer)).isZero();
    }

    @Test
    void theJobRefusesAMonthThatHasNotEnded() {
        YearMonth current = YearMonth.now(ZoneOffset.UTC);
        subscribe(createCustomer(), createPlan("INR", tier(createMeter(), 0, null, 1)), current.atDay(1).toString(), null);

        var response = post("/invoice-runs", "{\"period\":\"" + current + "\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("has not ended");
    }

    // ---- helpers

    private long invoiceTotalFor(String planId, String meterId, long quantity) {
        String customer = createCustomer();
        subscribe(customer, planId, "2025-01-01", null);
        sendEvent(customer, meterId, quantity, "2025-03-05T00:00:00Z");
        var response = generate(customer, MARCH);
        assertThat(response.statusCode()).isEqualTo(201);
        return Long.parseLong(find(response.body(), "\"totalMinor\":(-?\\d+)"));
    }

    private HttpResponse<String> generate(String customerId, String period) {
        return post("/invoices", "{\"customerId\":\"" + customerId + "\",\"period\":\"" + period + "\"}");
    }

    private long count(String sql, String customerId) {
        return jdbc.queryForObject(sql, Long.class, customerId);
    }

    /** The amountMinor of the line with this meter and kind. */
    private static long lineAmount(String invoiceJson, String meterId, String kind) {
        Matcher m = Pattern.compile("\\{\"meterId\":\"" + meterId + "\"[^}]*\"kind\":\"" + kind
                + "\"[^}]*\"amountMinor\":(-?\\d+)\\}").matcher(invoiceJson);
        assertThat(m.find()).as("%s line for meter %s in %s", kind, meterId, invoiceJson).isTrue();
        return Long.parseLong(m.group(1));
    }

    /** The JSON object of one customer's entry in a job response. */
    private static String runItem(String runJson, String customerId) {
        Matcher m = Pattern.compile("\\{\"customerId\":\"" + customerId + "\"[^}]*\\}").matcher(runJson);
        assertThat(m.find()).as("run item for %s in %s", customerId, runJson).isTrue();
        return m.group();
    }

    private static String find(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        assertThat(m.find()).as(regex + " in " + text).isTrue();
        return m.group(1);
    }

    private String createPlan(String currency, String... tiers) {
        var response = post("/plans", "{\"name\":\"" + unique("plan") + "\",\"currency\":\"" + currency
                + "\",\"tiers\":[" + String.join(",", tiers) + "]}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        return idOf(response.body());
    }

    private static String tier(String meterId, long fromQty, Integer toQty, long unitPriceMinor) {
        return "{\"meterId\":\"" + meterId + "\",\"fromQty\":" + fromQty + ",\"toQty\":" + toQty
                + ",\"unitPriceMinor\":" + unitPriceMinor + "}";
    }

    private void subscribe(String customerId, String planId, String start, String end) {
        var response = post("/subscriptions", "{\"customerId\":\"" + customerId + "\",\"planId\":\"" + planId
                + "\",\"startDate\":\"" + start + "\",\"endDate\":" + (end == null ? "null" : "\"" + end + "\"") + "}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    private void sendEvent(String customer, String meter, long quantity, String occurredAt) {
        var response = post("/events", "{\"eventId\":\"" + unique("e") + "\",\"customerId\":\"" + customer
                + "\",\"meterId\":\"" + meter + "\",\"quantity\":" + quantity + ",\"occurredAt\":\"" + occurredAt + "\"}");
        assertThat(response.statusCode()).isIn(200, 201);
    }
}
