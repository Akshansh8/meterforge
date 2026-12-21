package dev.meterforge;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Starts the real application against a real Postgres (Testcontainers), shared by all integration tests.
 * Requests use the JDK HttpClient for now; REST Assured arrives with the API test suite (plan, weeks 6-7).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class AbstractIntegrationTest {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private final HttpClient client = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int port;

    protected int port() {
        return port;
    }

    HttpResponse<String> get(String path) {
        return send(HttpRequest.newBuilder().GET(), path);
    }

    HttpResponse<String> post(String path, String json) {
        return send(HttpRequest.newBuilder().POST(BodyPublishers.ofString(json)), path);
    }

    private HttpResponse<String> send(HttpRequest.Builder builder, String path) {
        try {
            return client.send(builder.uri(URI.create("http://localhost:" + port + path))
                    .header("Content-Type", "application/json").build(), BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    String createMeter() {
        var response = post("/meters", "{\"code\":\"" + unique("meter") + "\",\"unit\":\"count\"}");
        assertThat(response.statusCode()).isEqualTo(201);
        return idOf(response.body());
    }

    String createCustomer() {
        var response = post("/customers", "{\"name\":\"Test\",\"email\":\"" + unique("c") + "@example.com\"}");
        assertThat(response.statusCode()).isEqualTo(201);
        return idOf(response.body());
    }

    /** First "id" in a JSON response, which is the top-level id for the responses used here. */
    static String idOf(String json) {
        Matcher m = Pattern.compile("\"id\":\"([0-9a-f-]{36})\"").matcher(json);
        assertThat(m.find()).as("id in " + json).isTrue();
        return m.group(1);
    }

    /** Tests share one database, so each test uses values no other test touches. */
    static String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }
}
