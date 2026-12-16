package io.github.oussamasghaer.labs.l02;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.model.SimpleResponse;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@DisplayName("L02 steps 1-2, 5: API generated from the contract, responses match it")
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class ContractCheck {

    private static final OpenApiInteractionValidator CONTRACT =
            OpenApiInteractionValidator.createForSpecificationUrl("openapi/accounts.yaml").build();

    @DynamicPropertySource
    static void keycloak(DynamicPropertyRegistry registry) {
        LabStack.register(registry);
    }

    @Autowired
    private Environment env;

    @Autowired
    private ApplicationContext context;

    private HttpResponse<String> call(String path, String user) throws Exception {
        return LabStack.get(env.getRequiredProperty("local.server.port", Integer.class), path, LabStack.token(user));
    }

    private void assertMatchesContract(String path, HttpResponse<String> response) {
        var simple = SimpleResponse.Builder.status(response.statusCode())
                .withContentType(response.headers().firstValue("Content-Type").orElse(""))
                .withBody(response.body()).build();
        var report = CONTRACT.validateResponse(path.replaceAll("\\?.*", ""), Request.Method.GET, simple);
        assertThat(report.getMessages()).as(path + " -> " + response.body()).isEmpty();
    }

    @Test
    void controller_should_implement_the_generated_interface() throws Exception {
        Class<?> api = Class.forName("io.github.oussamasghaer.labs.l02.api.AccountsApi");
        assertThat(api.isInterface()).isTrue();
        assertThat(context.getBeanNamesForType(api)).as("a bean implementing the generated AccountsApi").isNotEmpty();
    }

    @Test
    void my_accounts_should_match_the_contract() throws Exception {
        var response = call("/api/v1/me/accounts", "celine");
        assertThat(response.statusCode()).isEqualTo(200);
        assertMatchesContract("/api/v1/me/accounts", response);
        assertThat(JsonPath.<java.util.List<String>>read(response.body(), "$[*].accountId"))
                .containsExactlyInAnyOrder("ACC-000001", "ACC-000002");
    }

    @Test
    void account_page_should_match_the_contract() throws Exception {
        var response = call("/api/v1/accounts?page=1&size=5", "agent");
        assertThat(response.statusCode()).isEqualTo(200);
        assertMatchesContract("/api/v1/accounts", response);
        assertThat((Integer) JsonPath.read(response.body(), "$.totalElements")).isEqualTo(20);
        assertThat((Integer) JsonPath.read(response.body(), "$.content.length()")).isEqualTo(5);
        assertThat((String) JsonPath.read(response.body(), "$.content[0].accountId")).isEqualTo("ACC-000006");
    }

    @Test
    void unknown_account_should_be_a_problem_json_404() throws Exception {
        var response = call("/api/v1/accounts/ACC-999999", "agent");
        assertThat(response.statusCode()).isEqualTo(404);
        assertMatchesContract("/api/v1/accounts/ACC-999999", response);
    }

    @Test
    void invalid_page_size_should_be_a_problem_json_400() throws Exception {
        var response = call("/api/v1/accounts?size=500", "agent");
        assertThat(response.statusCode()).isEqualTo(400);
        assertMatchesContract("/api/v1/accounts", response);
    }
}
