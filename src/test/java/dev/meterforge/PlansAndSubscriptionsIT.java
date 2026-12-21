package dev.meterforge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class PlansAndSubscriptionsIT extends AbstractIntegrationTest {

    // ---- plans

    @Test
    void createdPlanIsReturnedWithItsTiersInOrder() {
        String meterId = createMeter();
        // sent out of order on purpose: the response lists tiers by meter, then fromQty
        String body = plan(unique("pro"), "INR",
                tier(meterId, 1000, null, 10),
                tier(meterId, 0, 1000, 0));

        var created = post("/plans", body);
        assertThat(created.statusCode()).isEqualTo(201);

        var fetched = get("/plans/" + idOf(created.body()));
        assertThat(fetched.statusCode()).isEqualTo(200);
        assertThat(fetched.body()).contains("\"currency\":\"INR\"");
        int free = fetched.body().indexOf("\"fromQty\":0");
        int paid = fetched.body().indexOf("\"fromQty\":1000");
        assertThat(free).isPositive();
        assertThat(paid).isGreaterThan(free);
        assertThat(fetched.body()).contains("\"unitPriceMinor\":10").contains("\"toQty\":1000");
    }

    @Test
    void planWithUnknownMeterIsRejected() {
        var response = post("/plans", plan(unique("ghost"), "INR", tier(UUID.randomUUID().toString(), 0, null, 5)));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("unknown meter");
    }

    @Test
    void malformedTiersAreRejected() {
        String meterId = createMeter();

        assertThat(post("/plans", plan(unique("p"), "INR", tier(meterId, 100, 100, 5))).statusCode())
                .as("toQty equal to fromQty").isEqualTo(400);
        assertThat(post("/plans", plan(unique("p"), "INR", tier(meterId, 100, 50, 5))).statusCode())
                .as("toQty below fromQty").isEqualTo(400);
        assertThat(post("/plans", plan(unique("p"), "INR", tier(meterId, 0, null, -1))).statusCode())
                .as("negative price").isEqualTo(400);
        assertThat(post("/plans", plan(unique("p"), "INR", tier(meterId, -1, null, 5))).statusCode())
                .as("negative fromQty").isEqualTo(400);
        assertThat(post("/plans", plan(unique("p"), "INR", tier(meterId, 0, null, 5), tier(meterId, 0, 10, 7)))
                .statusCode()).as("same meter and fromQty twice").isEqualTo(400);
    }

    @Test
    void tierSchedulesWithGapsOverlapsOrNoOpenEndAreRejected() {
        String meterId = createMeter();

        var gap = post("/plans", plan(unique("p"), "INR", tier(meterId, 0, 100, 1), tier(meterId, 101, null, 2)));
        var overlap = post("/plans", plan(unique("p"), "INR", tier(meterId, 0, 100, 1), tier(meterId, 50, null, 2)));
        var noStartAtZero = post("/plans", plan(unique("p"), "INR", tier(meterId, 10, null, 2)));
        var noOpenEnd = post("/plans", plan(unique("p"), "INR", tier(meterId, 0, 100, 1)));

        assertThat(gap.statusCode()).isEqualTo(400);
        assertThat(gap.body()).contains("gap");
        assertThat(overlap.statusCode()).isEqualTo(400);
        assertThat(overlap.body()).contains("overlap");
        assertThat(noStartAtZero.statusCode()).isEqualTo(400);
        assertThat(noOpenEnd.statusCode()).isEqualTo(400);
    }

    @Test
    void eachMeterInAPlanIsCheckedOnItsOwn() {
        String first = createMeter();
        String second = createMeter();

        var response = post("/plans", plan(unique("two"), "INR",
                tier(first, 0, null, 1), tier(second, 0, 100, 2), tier(second, 100, null, 1)));

        assertThat(response.statusCode()).isEqualTo(201);
    }

    @Test
    void invalidPlanFieldsAreRejected() {
        String meterId = createMeter();

        assertThat(post("/plans", plan(unique("p"), "inr", tier(meterId, 0, null, 5))).statusCode())
                .as("lowercase currency").isEqualTo(400);
        assertThat(post("/plans", plan(unique("p"), "RUPEES", tier(meterId, 0, null, 5))).statusCode())
                .as("long currency").isEqualTo(400);
        assertThat(post("/plans", plan("", "INR", tier(meterId, 0, null, 5))).statusCode())
                .as("blank name").isEqualTo(400);
        assertThat(post("/plans", plan(unique("p"), "INR")).statusCode()).as("no tiers").isEqualTo(400);
    }

    @Test
    void duplicatePlanNameIsRejectedWithConflict() {
        String meterId = createMeter();
        String body = plan(unique("dup"), "INR", tier(meterId, 0, null, 5));
        assertThat(post("/plans", body).statusCode()).isEqualTo(201);

        assertThat(post("/plans", body).statusCode()).isEqualTo(409);
    }

    @Test
    void unknownPlanIsNotFound() {
        assertThat(get("/plans/" + UUID.randomUUID()).statusCode()).isEqualTo(404);
    }

    // ---- subscriptions

    @Test
    void subscriptionCanBeCreatedWithAndWithoutEndDate() {
        String customerId = createCustomer();
        String planId = createPlan();

        var open = post("/subscriptions", subscription(customerId, planId, "2027-01-01", null));
        var bounded = post("/subscriptions", subscription(customerId, planId, "2027-01-01", "2027-12-31"));

        assertThat(open.statusCode()).isEqualTo(201);
        assertThat(open.body()).contains("\"startDate\":\"2027-01-01\"").contains("\"endDate\":null");
        assertThat(bounded.statusCode()).isEqualTo(201);
        assertThat(bounded.body()).contains("\"endDate\":\"2027-12-31\"");
    }

    @Test
    void subscriptionWithSameStartAndEndDateIsAllowed() {
        var response = post("/subscriptions",
                subscription(createCustomer(), createPlan(), "2027-03-01", "2027-03-01"));

        assertThat(response.statusCode()).isEqualTo(201);
    }

    @Test
    void subscriptionEndingBeforeItStartsIsRejected() {
        var response = post("/subscriptions",
                subscription(createCustomer(), createPlan(), "2027-02-01", "2027-01-31"));

        assertThat(response.statusCode()).isEqualTo(400);
    }

    @Test
    void subscriptionWithUnknownCustomerOrPlanIsRejected() {
        String customerId = createCustomer();
        String planId = createPlan();

        var unknownCustomer = post("/subscriptions",
                subscription(UUID.randomUUID().toString(), planId, "2027-01-01", null));
        var unknownPlan = post("/subscriptions",
                subscription(customerId, UUID.randomUUID().toString(), "2027-01-01", null));

        assertThat(unknownCustomer.statusCode()).isEqualTo(400);
        assertThat(unknownCustomer.body()).contains("unknown customer");
        assertThat(unknownPlan.statusCode()).isEqualTo(400);
        assertThat(unknownPlan.body()).contains("unknown plan");
    }

    @Test
    void subscriptionWithMissingOrBadFieldsIsRejected() {
        assertThat(post("/subscriptions", "{}").statusCode()).isEqualTo(400);
        assertThat(post("/subscriptions",
                subscription(createCustomer(), createPlan(), "not-a-date", null)).statusCode()).isEqualTo(400);
    }

    // ---- helpers

    private String createPlan() {
        var response = post("/plans", plan(unique("plan"), "INR", tier(createMeter(), 0, null, 5)));
        assertThat(response.statusCode()).isEqualTo(201);
        return idOf(response.body());
    }

    private static String plan(String name, String currency, String... tiers) {
        return "{\"name\":\"" + name + "\",\"currency\":\"" + currency + "\",\"tiers\":["
                + String.join(",", tiers) + "]}";
    }

    private static String tier(String meterId, long fromQty, Integer toQty, long unitPriceMinor) {
        return "{\"meterId\":\"" + meterId + "\",\"fromQty\":" + fromQty + ",\"toQty\":" + toQty
                + ",\"unitPriceMinor\":" + unitPriceMinor + "}";
    }

    private static String subscription(String customerId, String planId, String start, String end) {
        return "{\"customerId\":\"" + customerId + "\",\"planId\":\"" + planId + "\",\"startDate\":\""
                + start + "\",\"endDate\":" + (end == null ? "null" : "\"" + end + "\"") + "}";
    }
}
