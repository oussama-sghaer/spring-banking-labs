package io.github.oussamasghaer.labs.l07.checks;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/** The fee and limit rules seen from outside, whatever your tests say. Contract: EXERCISE.md. */
@DisplayName("L07: payment fees and limits over HTTP")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PaymentRulesCheck extends PostgresTestBase {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort
    int port;

    private static String newAccount() {
        return "ACC-T-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private HttpResponse<String> send(String debtor, long amountMinor, String currency, String scheme) throws Exception {
        String json = """
                {"debtorAccount":"%s","creditorAccount":"FR7630006000011234567890189","amountMinor":%d,"currency":"%s","scheme":"%s"}"""
                .formatted(debtor, amountMinor, currency, scheme);
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/payments"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private String pay(String debtor, long amountMinor, String scheme) throws Exception {
        var response = send(debtor, amountMinor, "EUR", scheme);
        assertThat(response.statusCode()).as("POST /api/v1/payments -> " + response.body()).isEqualTo(201);
        return response.body();
    }

    private static String status(String body) {
        return JsonPath.read(body, "$.status");
    }

    private static long fee(String body) {
        return ((Number) JsonPath.read(body, "$.feeMinor")).longValue();
    }

    @Test
    void sepa_credit_transfer_is_free() throws Exception {
        String body = pay(newAccount(), 25_000, "SEPA");
        assertThat(status(body)).isEqualTo("ACCEPTED");
        assertThat(fee(body)).isZero();
    }

    @Test
    void sepa_instant_costs_fifty_cents() throws Exception {
        String body = pay(newAccount(), 25_000, "INSTANT");
        assertThat(status(body)).isEqualTo("ACCEPTED");
        assertThat(fee(body)).isEqualTo(50);
    }

    @Test
    void swift_fee_is_one_per_mille_rounded_half_up_between_5_and_25_eur() throws Exception {
        assertThat(fee(pay(newAccount(), 100_000, "SWIFT"))).as("1,000.00 EUR -> minimum 5.00").isEqualTo(500);
        assertThat(fee(pay(newAccount(), 1_234_567, "SWIFT"))).as("12,345.67 EUR -> 12.35").isEqualTo(1_235);
        assertThat(fee(pay(newAccount(), 3_000_000, "SWIFT"))).as("30,000.00 EUR -> maximum 25.00").isEqualTo(2_500);
    }

    @Test
    void instant_payment_above_15000_eur_is_rejected_without_fee() throws Exception {
        String account = newAccount();
        assertThat(status(pay(account, 1_500_000, "INSTANT"))).as("exactly at the cap").isEqualTo("ACCEPTED");
        String body = pay(account, 1_500_001, "INSTANT");
        assertThat(status(body)).isEqualTo("REJECTED");
        assertThat((String) JsonPath.read(body, "$.reason")).isEqualTo("INSTANT_LIMIT");
        assertThat(fee(body)).isZero();
    }

    @Test
    void daily_limit_of_50000_eur_counts_only_accepted_payments() throws Exception {
        String account = newAccount();
        assertThat(status(pay(account, 3_000_000, "SEPA"))).isEqualTo("ACCEPTED");
        String crossing = pay(account, 2_500_000, "SEPA");
        assertThat(status(crossing)).as("30,000 + 25,000 > 50,000").isEqualTo("REJECTED");
        assertThat((String) JsonPath.read(crossing, "$.reason")).isEqualTo("DAILY_LIMIT");
        assertThat(status(pay(account, 2_000_000, "SWIFT"))).as("rejected payment did not use the limit; 50,000 exactly is allowed")
                .isEqualTo("ACCEPTED");
        assertThat(status(pay(account, 1, "SEPA"))).as("one cent over the limit").isEqualTo("REJECTED");
        assertThat(status(pay(newAccount(), 1_000_000, "SEPA"))).as("limits are per debtor account").isEqualTo("ACCEPTED");
    }

    @Test
    void invalid_requests_are_refused_with_400() throws Exception {
        assertThat(send(newAccount(), 0, "EUR", "SEPA").statusCode()).as("zero amount").isEqualTo(400);
        assertThat(send(newAccount(), -100, "EUR", "SEPA").statusCode()).as("negative amount").isEqualTo(400);
        assertThat(send(newAccount(), 100, "USD", "SEPA").statusCode()).as("only EUR accounts in this lab").isEqualTo(400);
        assertThat(send(newAccount(), 100, "EUR", "CHEQUE").statusCode()).as("unknown scheme").isEqualTo(400);
    }

    @Test
    void payment_is_stored_and_can_be_read_back() throws Exception {
        String account = newAccount();
        String created = pay(account, 1_234_567, "SWIFT");
        String id = JsonPath.read(created, "$.paymentId");

        var read = HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/payments/" + id)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(read.statusCode()).isEqualTo(200);
        assertThat(status(read.body())).isEqualTo("ACCEPTED");
        assertThat(fee(read.body())).isEqualTo(1_235);

        try (var c = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var s = c.prepareStatement("select count(*) from payment where debtor_account = ?")) {
            s.setString(1, account);
            try (var r = s.executeQuery()) {
                r.next();
                assertThat(r.getLong(1)).as("one row in table payment").isEqualTo(1);
            }
        }
        var unknown = HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/payments/" + UUID.randomUUID()))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(unknown.statusCode()).isEqualTo(404);
    }
}
