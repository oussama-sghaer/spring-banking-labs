package io.github.oussamasghaer.labs.l10;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import com.jayway.jsonpath.JsonPath;
import io.github.oussamasghaer.labs.l10.reactive.ReactiveApiApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** API style 1: WebFlux (EXERCISE.md "Contract", REST part). */
@SpringBootTest(classes = ReactiveApiApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "spring.main.web-application-type=reactive")
class WebFluxCheck {

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void assets(DynamicPropertyRegistry registry) {
        ApiLab.register(registry);
    }

    @Test
    void account_summary_comes_from_the_assets() throws Exception {
        var expected = ApiLab.expected().get("ACC-000001");
        var response = ApiLab.get(url("/api/v1/accounts/ACC-000001"), "application/json");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        String json = response.body();
        assertThat((String) JsonPath.read(json, "$.accountId")).isEqualTo("ACC-000001");
        assertThat((String) JsonPath.read(json, "$.iban")).isEqualTo("LU259992710947775204");
        assertThat(((Number) JsonPath.read(json, "$.balanceMinor")).longValue()).isEqualTo(expected.balanceMinor());
        assertThat((Integer) JsonPath.read(json, "$.transactionCount")).isEqualTo(expected.transactionCount());
        assertThat((String) JsonPath.read(json, "$.currency")).isEqualTo("EUR");
    }

    @Test
    void transactions_stream_as_ndjson_in_booking_order() throws Exception {
        var response = ApiLab.get(url("/api/v1/accounts/ACC-000003/transactions"), "application/x-ndjson");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/x-ndjson"));
        List<String> lines = Arrays.stream(response.body().split("\n")).filter(l -> !l.isBlank()).toList();
        assertThat(lines).as("one JSON object per line, one line per transaction")
                .hasSize(ApiLab.expected().get("ACC-000003").transactionCount());
        List<String> ids = lines.stream().map(l -> (String) JsonPath.read(l, "$.transactionId")).toList();
        assertThat(ids).containsExactlyElementsOf(ApiLab.transactionIds("ACC-000003"));
        assertThat(((Number) JsonPath.read(lines.getFirst(), "$.amountMinor")).longValue()).isPositive();
    }

    @Test
    void unknown_account_is_404() throws Exception {
        assertThat(ApiLab.get(url("/api/v1/accounts/ACC-000002"), "application/json").statusCode())
                .as("a known account must answer 200 first, so 404 means 'unknown', not 'no endpoint'").isEqualTo(200);
        assertThat(ApiLab.get(url("/api/v1/accounts/ACC-999999"), "application/json").statusCode()).isEqualTo(404);
        assertThat(ApiLab.get(url("/api/v1/accounts/ACC-999999/transactions"), "application/x-ndjson").statusCode())
                .isEqualTo(404);
    }

    private String url(String path) {
        return "http://localhost:" + port + path;
    }
}
