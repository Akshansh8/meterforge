package dev.meterforge.api;

import static io.restassured.RestAssured.given;

import java.util.UUID;

import dev.meterforge.AbstractIntegrationTest;

import io.restassured.builder.RequestSpecBuilder;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeEach;

/**
 * Base for the REST Assured API suite: black-box tests of the public HTTP contract, written the way a client
 * would use the API. Bodies are plain JSON strings so the tests do not depend on the application's own classes.
 */
abstract class AbstractApiTest extends AbstractIntegrationTest {

    private RequestSpecification spec;

    @BeforeEach
    void buildSpec() {
        spec = new RequestSpecBuilder().setBaseUri("http://localhost").setPort(port())
                .setContentType(ContentType.JSON).setAccept(ContentType.JSON).build();
    }

    /** A request pre-aimed at the running application. */
    RequestSpecification api() {
        return given().spec(spec);
    }

    /** Tests share one database, so each test uses values no other test touches. */
    static String uniq(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    String newMeter() {
        return api().body("{\"code\":\"" + uniq("meter") + "\",\"unit\":\"call\"}")
                .post("/meters").then().statusCode(201).extract().path("id");
    }

    String newCustomer() {
        return api().body("{\"name\":\"Acme\",\"email\":\"" + uniq("acme") + "@example.com\"}")
                .post("/customers").then().statusCode(201).extract().path("id");
    }

    /** Creates a plan from tier JSON objects built with {@link #tier}. */
    String newPlan(String currency, String... tiers) {
        return api().body("{\"name\":\"" + uniq("plan") + "\",\"currency\":\"" + currency + "\",\"tiers\":["
                        + String.join(",", tiers) + "]}")
                .post("/plans").then().statusCode(201).extract().path("id");
    }

    /** toQty null means open-ended. */
    static String tier(String meterId, long fromQty, Long toQty, long unitPriceMinor) {
        return "{\"meterId\":\"" + meterId + "\",\"fromQty\":" + fromQty + ",\"toQty\":" + toQty
                + ",\"unitPriceMinor\":" + unitPriceMinor + "}";
    }

    void subscribe(String customerId, String planId, String startDate) {
        api().body("{\"customerId\":\"" + customerId + "\",\"planId\":\"" + planId + "\",\"startDate\":\""
                        + startDate + "\"}")
                .post("/subscriptions").then().statusCode(201);
    }

    static String eventJson(String eventId, String customerId, String meterId, long quantity, String occurredAt) {
        return "{\"eventId\":\"" + eventId + "\",\"customerId\":\"" + customerId + "\",\"meterId\":\"" + meterId
                + "\",\"quantity\":" + quantity + ",\"occurredAt\":\"" + occurredAt + "\"}";
    }

    /** Sends one event with a fresh id and expects it to be accepted. */
    void ingest(String customerId, String meterId, long quantity, String occurredAt) {
        api().body(eventJson(uniq("evt"), customerId, meterId, quantity, occurredAt))
                .post("/events").then().statusCode(201);
    }
}
