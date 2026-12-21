package dev.meterforge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

class CustomersAndMetersIT extends AbstractIntegrationTest {

    @Test
    void createdCustomerCanBeFetched() {
        String email = unique("acme") + "@example.com";

        var created = post("/customers", "{\"name\":\"Acme\",\"email\":\"" + email + "\"}");
        assertThat(created.statusCode()).isEqualTo(201);
        String id = idOf(created.body());

        var fetched = get("/customers/" + id);
        assertThat(fetched.statusCode()).isEqualTo(200);
        assertThat(fetched.body()).contains("\"email\":\"" + email + "\"").contains("\"name\":\"Acme\"");
    }

    @Test
    void duplicateCustomerEmailIsRejectedWithConflict() {
        String body = "{\"name\":\"Dup\",\"email\":\"" + unique("dup") + "@example.com\"}";
        assertThat(post("/customers", body).statusCode()).isEqualTo(201);

        assertThat(post("/customers", body).statusCode()).isEqualTo(409);
    }

    @Test
    void invalidCustomerInputIsRejectedWithBadRequest() {
        assertThat(post("/customers", "{\"name\":\"\",\"email\":\"a@example.com\"}").statusCode()).isEqualTo(400);
        assertThat(post("/customers", "{\"name\":\"Bad\",\"email\":\"not-an-email\"}").statusCode()).isEqualTo(400);
        assertThat(post("/customers", "{not json").statusCode()).isEqualTo(400);
    }

    @Test
    void unknownCustomerIsNotFound() {
        assertThat(get("/customers/" + UUID.randomUUID()).statusCode()).isEqualTo(404);
    }

    @Test
    void createdMeterAppearsInList() {
        String code = unique("api_calls");

        var created = post("/meters", "{\"code\":\"" + code + "\",\"unit\":\"count\",\"description\":\"API calls\"}");
        assertThat(created.statusCode()).isEqualTo(201);

        var listed = get("/meters");
        assertThat(listed.statusCode()).isEqualTo(200);
        assertThat(listed.body()).contains("\"code\":\"" + code + "\"");
    }

    @Test
    void duplicateMeterCodeIsRejectedWithConflict() {
        String body = "{\"code\":\"" + unique("dup_meter") + "\",\"unit\":\"gb\"}";
        assertThat(post("/meters", body).statusCode()).isEqualTo(201);

        assertThat(post("/meters", body).statusCode()).isEqualTo(409);
    }

    @Test
    void invalidMeterInputIsRejectedWithBadRequest() {
        assertThat(post("/meters", "{\"code\":\"Bad Code!\",\"unit\":\"count\"}").statusCode()).isEqualTo(400);
        assertThat(post("/meters", "{\"code\":\"no_unit\",\"unit\":\"\"}").statusCode()).isEqualTo(400);
    }

    private static String idOf(String json) {
        Matcher m = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(json);
        assertThat(m.find()).as("id in " + json).isTrue();
        return m.group(1);
    }
}
