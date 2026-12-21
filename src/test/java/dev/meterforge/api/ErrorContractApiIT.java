package dev.meterforge.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.emptyString;

import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Every failure, whatever its cause, answers with the same JSON shape {"error": "..."} and the right status,
 * so a client has one thing to parse.
 */
class ErrorContractApiIT extends AbstractApiTest {

    private static final String SOME_ID = UUID.randomUUID().toString();

    record Case(String name, String method, String path, String body, int status) {
        @Override
        public String toString() {
            return name;
        }
    }

    static Stream<Arguments> failures() {
        return Stream.of(
                new Case("customer: empty body", "POST", "/customers", "{}", 400),
                new Case("customer: bad email", "POST", "/customers", "{\"name\":\"A\",\"email\":\"nope\"}", 400),
                new Case("customer: not JSON", "POST", "/customers", "this is not json", 400),
                new Case("customer: unknown id", "GET", "/customers/" + SOME_ID, null, 404),
                new Case("customer: id not a UUID", "GET", "/customers/abc", null, 400),
                new Case("meter: bad code", "POST", "/meters", "{\"code\":\"Bad Code\",\"unit\":\"x\"}", 400),
                new Case("meter: unknown id", "GET", "/meters/" + SOME_ID, null, 404),
                new Case("plan: no tiers", "POST", "/plans", "{\"name\":\"p\",\"currency\":\"INR\",\"tiers\":[]}", 400),
                new Case("plan: bad currency", "POST", "/plans",
                        "{\"name\":\"p\",\"currency\":\"inr\",\"tiers\":[{\"meterId\":\"" + SOME_ID
                                + "\",\"fromQty\":0,\"unitPriceMinor\":1}]}", 400),
                new Case("plan: unknown meter", "POST", "/plans",
                        "{\"name\":\"p\",\"currency\":\"INR\",\"tiers\":[{\"meterId\":\"" + SOME_ID
                                + "\",\"fromQty\":0,\"unitPriceMinor\":1}]}", 400),
                new Case("plan: unknown id", "GET", "/plans/" + SOME_ID, null, 404),
                new Case("subscription: empty body", "POST", "/subscriptions", "{}", 400),
                new Case("event: empty body", "POST", "/events", "{}", 400),
                new Case("event: zero quantity", "POST", "/events",
                        AbstractApiTest.eventJson("e", SOME_ID, SOME_ID, 0, "2025-03-05T00:00:00Z"), 400),
                new Case("event: unknown customer and meter", "POST", "/events",
                        AbstractApiTest.eventJson("e", SOME_ID, SOME_ID, 1, "2025-03-05T00:00:00Z"), 400),
                new Case("batch: empty list", "POST", "/events/batch", "{\"events\":[]}", 400),
                new Case("usage: missing range", "GET", "/customers/" + SOME_ID + "/usage", null, 400),
                new Case("usage: reversed range", "GET", "/customers/" + SOME_ID
                        + "/usage?from=2025-04-01T00:00:00Z&to=2025-03-01T00:00:00Z", null, 400),
                new Case("usage: unknown customer", "GET", "/customers/" + SOME_ID
                        + "/usage?from=2025-03-01T00:00:00Z&to=2025-04-01T00:00:00Z", null, 404),
                new Case("invoice: bad period", "POST", "/invoices",
                        "{\"customerId\":\"" + SOME_ID + "\",\"period\":\"March\"}", 400),
                new Case("invoice: unknown customer", "POST", "/invoices",
                        "{\"customerId\":\"" + SOME_ID + "\",\"period\":\"2025-03\"}", 404),
                new Case("invoice: unknown id", "GET", "/invoices/" + SOME_ID, null, 404),
                new Case("invoice run: bad period", "POST", "/invoice-runs", "{\"period\":\"2025-13\"}", 400),
                new Case("unknown route", "GET", "/no/such/route", null, 404),
                new Case("wrong method", "DELETE", "/customers", null, 405)
        ).map(Arguments::of);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("failures")
    void failureUsesTheSameErrorShape(Case c) {
        var request = api();
        if (c.body() != null) {
            request = request.body(c.body());
        }

        request.request(c.method(), c.path()).then()
                .statusCode(c.status())
                .contentType(containsString("json"))
                .body("error", not(emptyString()));
    }

    @Test
    void noSubscriptionIsAConflictNotAServerError() {
        api().body("{\"customerId\":\"" + newCustomer() + "\",\"period\":\"2025-03\"}")
                .post("/invoices").then().statusCode(409).body("error", containsString("subscription"));
    }

    @Test
    void errorsNeverLeakInternals() {
        api().body("{\"customerId\":\"" + SOME_ID + "\",\"period\":\"2025-03\"}")
                .post("/invoices").then().body("error", not(containsString("Exception")))
                .body("error", not(containsString("org.springframework")));
        api().get("/customers/abc").then().body("error", equalTo("malformed request"));
    }
}
