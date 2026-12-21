package dev.meterforge.api;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;

import org.junit.jupiter.api.Test;

/**
 * One customer's life through the public API only, touching the plan's hard problems in order: duplicate
 * events, tiered pricing, money, UTC periods, a late event, and a re-runnable invoice job.
 */
class BillingStoryApiIT extends AbstractApiTest {

    @Test
    void aCustomersMonthFromFirstEventToAdjustedInvoice() {
        // Setup: "first 1,000 calls free, then 10 each" in INR minor units (paise).
        String calls = newMeter();
        String customer = newCustomer();
        subscribe(customer, newPlan("INR", tier(calls, 0, 1000L, 0), tier(calls, 1000, null, 10)), "2025-01-01");

        // Duplicate events: a client retrying the same event must not be billed twice.
        String retried = uniq("retry");
        String retriedBody = eventJson(retried, customer, calls, 400, "2025-03-02T09:00:00Z");
        api().body(retriedBody).post("/events").then().statusCode(201).body("status", equalTo("ACCEPTED"));
        api().body(retriedBody).post("/events").then().statusCode(200).body("status", equalTo("DUPLICATE"));
        api().body(retriedBody).post("/events").then().statusCode(200).body("status", equalTo("DUPLICATE"));

        // A batch with one repeat inside it.
        String batchRepeat = uniq("batch");
        api().body("{\"events\":[" + eventJson(batchRepeat, customer, calls, 500, "2025-03-10T09:00:00Z") + ","
                        + eventJson(batchRepeat, customer, calls, 500, "2025-03-10T09:00:00Z") + "]}")
                .post("/events/batch").then().statusCode(200)
                .body("accepted", equalTo(1)).body("duplicates", equalTo(1));

        // Time zones: 23:30 on 31 March in UTC-5 is 04:30 on 1 April UTC, so it belongs to April.
        ingest(customer, calls, 77, "2025-03-31T23:30:00-05:00");
        // The last instant of March in UTC stays in March.
        ingest(customer, calls, 200, "2025-03-31T23:59:59Z");

        // Usage: 400 + 500 + 200 = 1100 in March; the 77 landed in April.
        api().queryParam("from", "2025-03-01T00:00:00Z").queryParam("to", "2025-04-01T00:00:00Z")
                .get("/customers/{id}/usage", customer).then().statusCode(200)
                .body("meters[0].totalQuantity", equalTo(1100)).body("meters[0].eventCount", equalTo(3));

        // Tiered pricing: 1000 free + 100 * 10 = 1000 paise.
        String marchInvoice = api().body("{\"customerId\":\"" + customer + "\",\"period\":\"2025-03\"}")
                .post("/invoices").then().statusCode(201)
                .body("totalMinor", equalTo(1000))
                .body("lines", hasSize(1))
                .extract().path("id");

        // Re-running the invoice job for the same month changes nothing.
        api().body("{\"customerId\":\"" + customer + "\",\"period\":\"2025-03\"}")
                .post("/invoices").then().statusCode(200).body("id", equalTo(marchInvoice))
                .body("totalMinor", equalTo(1000));
        api().get("/customers/{id}/invoices", customer).then().body("$", hasSize(1));

        // A late March event arrives after the invoice exists.
        ingest(customer, calls, 50, "2025-03-15T12:00:00Z");
        api().get("/invoices/{id}", marchInvoice).then().body("totalMinor", equalTo(1000)); // never rewritten

        // April's invoice: its own 77 calls (free tier) plus an adjustment of 50 * 10 = 500 for March.
        api().body("{\"customerId\":\"" + customer + "\",\"period\":\"2025-04\"}")
                .post("/invoices").then().statusCode(201)
                .body("totalMinor", equalTo(500))
                .body("lines.find { it.kind == 'USAGE' }.quantity", equalTo(77))
                .body("lines.find { it.kind == 'USAGE' }.amountMinor", equalTo(0))
                .body("lines.find { it.kind == 'ADJUSTMENT' }.usagePeriodStart", equalTo("2025-03-01"))
                .body("lines.find { it.kind == 'ADJUSTMENT' }.quantity", equalTo(50))
                .body("lines.find { it.kind == 'ADJUSTMENT' }.amountMinor", equalTo(500));
    }

    @Test
    void theJobIsolatesAFailingCustomerAndRetriesSafely() {
        String priced = newMeter();
        String unpriced = newMeter();
        String plan = newPlan("INR", tier(priced, 0, null, 2));
        String good = newCustomer();
        String broken = newCustomer();
        // Own month (2023-02), so other tests' customers are not part of this run.
        subscribe(good, plan, "2023-02-01");
        subscribe(broken, plan, "2023-02-01");
        ingest(good, priced, 10, "2023-02-10T00:00:00Z");
        ingest(broken, unpriced, 1, "2023-02-10T00:00:00Z");

        for (String run : new String[] {"first", "second"}) {
            var response = api().body("{\"period\":\"2023-02\"}").post("/invoice-runs").then().statusCode(200);
            response.body("items.find { it.customerId == '" + good + "' }.status",
                    equalTo(run.equals("first") ? "CREATED" : "EXISTING"));
            response.body("items.find { it.customerId == '" + broken + "' }.status", equalTo("FAILED"));
        }
        api().get("/customers/{id}/invoices", good).then().body("$", hasSize(1)).body("[0].totalMinor", equalTo(20));
        api().get("/customers/{id}/invoices", broken).then().body("$", hasSize(0));
    }
}
