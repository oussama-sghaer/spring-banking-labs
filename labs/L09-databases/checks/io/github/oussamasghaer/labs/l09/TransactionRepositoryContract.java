package io.github.oussamasghaer.labs.l09;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.JdbcDatabaseContainer;

/**
 * The same repository behaviour on every database. Each subclass starts one database; the context is
 * closed after the class, and the container stops, so only one database runs at a time.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
abstract class TransactionRepositoryContract {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    int port;

    abstract JdbcDatabaseContainer<?> database();

    static String newAccount() {
        return "ACC-T" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    HttpResponse<String> post(String accountId, String transactionId, String bookedAt, long amountMinor, String description) throws Exception {
        String body = """
                {"transactionId":"%s","accountId":"%s","bookedAt":"%s","amountMinor":%d,"currency":"EUR","description":"%s"}"""
                .formatted(transactionId, accountId, bookedAt, amountMinor, description);
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/transactions"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    void book(String accountId, String transactionId, String bookedAt, long amountMinor) throws Exception {
        var response = post(accountId, transactionId, bookedAt, amountMinor, "test");
        assertThat(response.statusCode()).as("POST /api/v1/transactions -> " + response.body()).isEqualTo(201);
    }

    HttpResponse<String> get(String path) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    String ok(String path) throws Exception {
        var response = get(path);
        assertThat(response.statusCode()).as("GET " + path + " -> " + response.body()).isEqualTo(200);
        return response.body();
    }

    Connection connection() throws Exception {
        var db = database();
        return DriverManager.getConnection(db.getJdbcUrl(), db.getUsername(), db.getPassword());
    }

    @Test
    void a_transaction_is_stored_and_read_back_unchanged() throws Exception {
        String account = newAccount();
        String id = UUID.randomUUID().toString();
        var created = post(account, id, "2026-01-15T10:20:30.123Z", -12_345, "Café Zürich 12 € ✓");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);

        String body = ok("/api/v1/accounts/" + account + "/transactions?from=2026-01-01T00:00:00Z&to=2026-02-01T00:00:00Z&page=0&size=10");
        assertThat((List<?>) JsonPath.read(body, "$.items")).hasSize(1);
        assertThat((String) JsonPath.read(body, "$.items[0].transactionId")).isEqualTo(id);
        assertThat(((Number) JsonPath.read(body, "$.items[0].amountMinor")).longValue()).isEqualTo(-12_345);
        assertThat(Instant.parse(JsonPath.read(body, "$.items[0].bookedAt"))).as("UTC instant with milliseconds kept")
                .isEqualTo(Instant.parse("2026-01-15T10:20:30.123Z"));
        assertThat((String) JsonPath.read(body, "$.items[0].description")).as("Unicode kept (NVARCHAR / utf8mb4)")
                .isEqualTo("Café Zürich 12 € ✓");
    }

    @Test
    void a_duplicate_transaction_id_is_a_conflict() throws Exception {
        String account = newAccount();
        String id = UUID.randomUUID().toString();
        book(account, id, "2026-01-02T09:00:00Z", 1_000);
        var again = post(account, id, "2026-01-02T09:00:00Z", 1_000, "test");
        assertThat(again.statusCode()).as("same transactionId again -> " + again.body()).isEqualTo(409);
    }

    @Test
    void a_statement_page_is_sorted_newest_first_and_limited_to_the_period() throws Exception {
        String account = newAccount();
        for (int day = 1; day <= 25; day++) {
            book(account, "TX-%s-%02d".formatted(account, day), "2026-02-%02dT08:00:00Z".formatted(day), day * 100L);
        }
        book(account, "TX-%s-JAN".formatted(account), "2026-01-31T23:59:59.999Z", 7);
        book(account, "TX-%s-MAR".formatted(account), "2026-03-01T00:00:00Z", 7);

        String body = ok("/api/v1/accounts/" + account + "/transactions?from=2026-02-01T00:00:00Z&to=2026-03-01T00:00:00Z&page=1&size=10");
        List<String> ids = JsonPath.read(body, "$.items[*].transactionId");
        assertThat(ids).as("page 1 of 10, newest first: days 15 down to 6").containsExactlyElementsOf(
                java.util.stream.IntStream.rangeClosed(6, 15).map(d -> 21 - d).mapToObj(d -> "TX-%s-%02d".formatted(account, d)).toList());
        assertThat((Integer) JsonPath.read(body, "$.page")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(body, "$.size")).isEqualTo(10);
        String last = ok("/api/v1/accounts/" + account + "/transactions?from=2026-02-01T00:00:00Z&to=2026-03-01T00:00:00Z&page=2&size=10");
        assertThat((List<?>) JsonPath.read(last, "$.items")).as("25 in February: page 2 has 5; from inclusive, to exclusive").hasSize(5);
    }

    @Test
    void the_balance_sums_signed_amounts_beyond_32_bits() throws Exception {
        String account = newAccount();
        book(account, UUID.randomUUID().toString(), "2026-01-03T10:00:00Z", 9_000_000_000_000L);
        book(account, UUID.randomUUID().toString(), "2026-01-04T10:00:00Z", -1_250L);
        book(account, UUID.randomUUID().toString(), "2026-01-05T10:00:00Z", 75L);

        String body = ok("/api/v1/accounts/" + account + "/balance");
        assertThat(((Number) JsonPath.read(body, "$.balanceMinor")).longValue()).isEqualTo(8_999_999_998_825L);
        assertThat((Integer) JsonPath.read(body, "$.transactionCount")).isEqualTo(3);
    }

    @Test
    void an_unknown_account_has_an_empty_statement_and_a_zero_balance() throws Exception {
        String account = newAccount();
        String body = ok("/api/v1/accounts/" + account + "/transactions?from=2026-01-01T00:00:00Z&to=2026-02-01T00:00:00Z&page=0&size=10");
        assertThat((List<?>) JsonPath.read(body, "$.items")).isEmpty();
        assertThat(((Number) JsonPath.read(ok("/api/v1/accounts/" + account + "/balance"), "$.balanceMinor")).longValue()).isZero();
    }
}
