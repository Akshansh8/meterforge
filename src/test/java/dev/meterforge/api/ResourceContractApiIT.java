package dev.meterforge.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import org.junit.jupiter.api.Test;

/** The shape of every resource: status codes, fields, and what comes back when it is read again. */
class ResourceContractApiIT extends AbstractApiTest {

    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    @Test
    void healthReportsOk() {
        api().get("/health").then().statusCode(200).body("status", equalTo("ok"));
    }

    @Test
    void customerIsCreatedAndReadBack() {
        String email = uniq("ada") + "@example.com";

        String id = api().body("{\"name\":\"Ada\",\"email\":\"" + email + "\"}")
                .post("/customers").then().statusCode(201)
                .body("id", matchesPattern(UUID_PATTERN))
                .body("name", equalTo("Ada"))
                .body("email", equalTo(email))
                .body("createdAt", notNullValue())
                .extract().path("id");

        api().get("/customers/{id}", id).then().statusCode(200)
                .body("id", equalTo(id)).body("email", equalTo(email));
    }

    @Test
    void duplicateCustomerEmailIsAConflict() {
        String email = uniq("dup") + "@example.com";
        String body = "{\"name\":\"Dup\",\"email\":\"" + email + "\"}";
        api().body(body).post("/customers").then().statusCode(201);

        api().body(body).post("/customers").then().statusCode(409).body("error", notNullValue());
    }

    @Test
    void meterIsCreatedAndReadBack() {
        String code = uniq("api_calls");

        String id = api().body("{\"code\":\"" + code + "\",\"unit\":\"call\",\"description\":\"Billable calls\"}")
                .post("/meters").then().statusCode(201)
                .body("code", equalTo(code)).body("unit", equalTo("call"))
                .body("description", equalTo("Billable calls"))
                .extract().path("id");

        api().get("/meters/{id}", id).then().statusCode(200).body("code", equalTo(code));
        api().get("/meters").then().statusCode(200).body("code", org.hamcrest.Matchers.hasItem(code));
    }

    @Test
    void planReturnsItsTiersOrderedByFromQty() {
        String meter = newMeter();

        String id = newPlan("INR", tier(meter, 1000, null, 10), tier(meter, 0, 1000L, 0));

        api().get("/plans/{id}", id).then().statusCode(200)
                .body("currency", equalTo("INR"))
                .body("tiers", hasSize(2))
                .body("tiers[0].fromQty", equalTo(0)).body("tiers[0].toQty", equalTo(1000))
                .body("tiers[0].unitPriceMinor", equalTo(0))
                .body("tiers[1].fromQty", equalTo(1000)).body("tiers[1].toQty", nullValue())
                .body("tiers[1].unitPriceMinor", equalTo(10));
    }

    @Test
    void subscriptionIsCreatedWithAnOpenEnd() {
        String customer = newCustomer();
        String plan = newPlan("INR", tier(newMeter(), 0, null, 1));

        api().body("{\"customerId\":\"" + customer + "\",\"planId\":\"" + plan + "\",\"startDate\":\"2025-01-01\"}")
                .post("/subscriptions").then().statusCode(201)
                .body("customerId", equalTo(customer)).body("planId", equalTo(plan))
                .body("startDate", equalTo("2025-01-01")).body("endDate", nullValue());
    }

    @Test
    void singleEventIsAcceptedThenReportedAsDuplicate() {
        String customer = newCustomer();
        String meter = newMeter();
        String body = eventJson(uniq("evt"), customer, meter, 5, "2025-03-05T10:00:00Z");

        api().body(body).post("/events").then().statusCode(201).body("status", equalTo("ACCEPTED"));
        api().body(body).post("/events").then().statusCode(200).body("status", equalTo("DUPLICATE"));
    }

    @Test
    void batchReportsEachEventInInputOrderWithCounts() {
        String customer = newCustomer();
        String meter = newMeter();
        String repeated = uniq("same");

        api().body("{\"events\":[" + eventJson(repeated, customer, meter, 1, "2025-03-05T00:00:00Z") + ","
                        + eventJson(uniq("other"), customer, meter, 2, "2025-03-05T00:00:00Z") + ","
                        + eventJson(repeated, customer, meter, 1, "2025-03-05T00:00:00Z") + "]}")
                .post("/events/batch").then().statusCode(200)
                .body("results.status", org.hamcrest.Matchers.contains("ACCEPTED", "ACCEPTED", "DUPLICATE"))
                .body("results[0].eventId", equalTo(repeated))
                .body("accepted", equalTo(2)).body("duplicates", equalTo(1));
    }

    @Test
    void usageIsReportedPerMeterForAHalfOpenRange() {
        String customer = newCustomer();
        String meter = newMeter();
        ingest(customer, meter, 4, "2025-03-01T00:00:00Z");   // included: exactly at from
        ingest(customer, meter, 6, "2025-03-31T23:59:59Z");
        ingest(customer, meter, 100, "2025-04-01T00:00:00Z"); // excluded: exactly at to

        api().queryParam("from", "2025-03-01T00:00:00Z").queryParam("to", "2025-04-01T00:00:00Z")
                .get("/customers/{id}/usage", customer).then().statusCode(200)
                .body("customerId", equalTo(customer))
                .body("meters", hasSize(1))
                .body("meters[0].meterId", equalTo(meter))
                .body("meters[0].totalQuantity", equalTo(10))
                .body("meters[0].eventCount", equalTo(2));
    }

    @Test
    void invoiceHasHeaderLinesAndIsReadableByIdAndByCustomer() {
        String customer = newCustomer();
        String meter = newMeter();
        subscribe(customer, newPlan("USD", tier(meter, 0, null, 3)), "2025-01-01");
        ingest(customer, meter, 7, "2025-03-05T00:00:00Z");

        String id = api().body("{\"customerId\":\"" + customer + "\",\"period\":\"2025-03\"}")
                .post("/invoices").then().statusCode(201)
                .body("customerId", equalTo(customer))
                .body("periodStart", equalTo("2025-03-01")).body("periodEnd", equalTo("2025-04-01"))
                .body("currency", equalTo("USD")).body("totalMinor", equalTo(21))
                .body("lines", hasSize(1))
                .body("lines[0].kind", equalTo("USAGE")).body("lines[0].quantity", equalTo(7))
                .body("lines[0].amountMinor", equalTo(21)).body("lines[0].meterId", equalTo(meter))
                .extract().path("id");

        api().get("/invoices/{id}", id).then().statusCode(200).body("totalMinor", equalTo(21));
        api().get("/customers/{id}/invoices", customer).then().statusCode(200)
                .body("$", hasSize(1)).body("[0].id", equalTo(id));
    }

    @Test
    void responsesAreJson() {
        api().get("/health").then().contentType(containsString("json"));
    }
}
