package io.github.oussamasghaer.labs.l10;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import io.github.oussamasghaer.labs.l10.reactive.ReactiveApiApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** API style 2: Spring for GraphQL over WebFlux, schema src/main/resources/graphql/accounts.graphqls. */
@SpringBootTest(classes = ReactiveApiApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "spring.main.web-application-type=reactive")
class GraphQlCheck {

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void assets(DynamicPropertyRegistry registry) {
        ApiLab.register(registry);
    }

    @Test
    void account_query_returns_balance_and_the_first_page_of_transactions() throws Exception {
        String json = query("""
                { account(id: "ACC-000001") { id iban balance { amountMinor currency } transactions(first: 5) { id bookedAt } } }""");

        assertThat((String) JsonPath.read(json, "$.data.account.iban")).isEqualTo("LU259992710947775204");
        assertThat(((Number) JsonPath.read(json, "$.data.account.balance.amountMinor")).longValue())
                .isEqualTo(ApiLab.expected().get("ACC-000001").balanceMinor());
        List<String> ids = JsonPath.read(json, "$.data.account.transactions[*].id");
        assertThat(ids).containsExactlyElementsOf(ApiLab.transactionIds("ACC-000001").subList(0, 5));
    }

    @Test
    void after_continues_where_the_previous_page_ended() throws Exception {
        List<String> all = ApiLab.transactionIds("ACC-000005");
        String json = query("""
                { account(id: "ACC-000005") { transactions(first: 10, after: "%s") { id } } }""".formatted(all.get(9)));

        List<String> ids = JsonPath.read(json, "$.data.account.transactions[*].id");
        assertThat(ids).containsExactlyElementsOf(all.subList(10, 20));
    }

    @Test
    void unknown_account_is_null_not_an_error() throws Exception {
        String json = query("{ account(id: \"ACC-999999\") { id } }");

        assertThat((Object) JsonPath.read(json, "$.data.account")).isNull();
        assertThat(json).doesNotContain("\"errors\"");
    }

    @Test
    void accounts_by_customer_lists_every_account_of_that_customer() throws Exception {
        String json = query("{ accountsByCustomer(customerId: \"CUS-00004\") { id type balance { amountMinor } } }");

        List<String> ids = JsonPath.read(json, "$.data.accountsByCustomer[*].id");
        assertThat(ids).containsExactly("ACC-000005", "ACC-000006");
        List<Number> balances = JsonPath.read(json, "$.data.accountsByCustomer[*].balance.amountMinor");
        assertThat(balances.stream().map(Number::longValue).toList()).containsExactly(
                ApiLab.expected().get("ACC-000005").balanceMinor(), ApiLab.expected().get("ACC-000006").balanceMinor());
    }

    private String query(String graphQl) throws Exception {
        String body = "{\"query\":" + quote(graphQl) + "}";
        var response = ApiLab.post("http://localhost:" + port + "/graphql", "application/json", body,
                Map.of("Accept", "application/graphql-response+json, application/json"));
        assertThat(response.statusCode()).as("POST /graphql: " + response.body()).isEqualTo(200);
        return response.body();
    }

    private static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\"";
    }
}
