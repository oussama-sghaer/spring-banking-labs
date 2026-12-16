package io.github.oussamasghaer.labs.l02;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@DisplayName("L02 steps 3-4: OAuth2 resource server with Keycloak roles")
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class SecurityCheck {

    @DynamicPropertySource
    static void keycloak(DynamicPropertyRegistry registry) {
        LabStack.register(registry);
    }

    @Autowired
    private Environment env;

    private int status(String path, String user) throws Exception {
        String token = user == null ? null : LabStack.token(user);
        return LabStack.get(env.getRequiredProperty("local.server.port", Integer.class), path, token).statusCode();
    }

    @Test
    void should_reject_requests_without_a_token() throws Exception {
        assertThat(status("/api/v1/me/accounts", null)).isEqualTo(401);
        assertThat(status("/api/v1/accounts", null)).isEqualTo(401);
    }

    @Test
    void should_reject_a_forged_token() throws Exception {
        String forged = "eyJhbGciOiJub25lIn0.eyJzdWIiOiJhZ2VudCIsInJlYWxtX2FjY2VzcyI6eyJyb2xlcyI6WyJiYWNrLW9mZmljZSJdfX0.";
        int port = env.getRequiredProperty("local.server.port", Integer.class);
        assertThat(LabStack.get(port, "/api/v1/accounts", forged).statusCode()).isEqualTo(401);
    }

    @Test
    void customer_should_only_read_own_accounts() throws Exception {
        assertThat(status("/api/v1/accounts/ACC-000001", "celine")).isEqualTo(200);
        assertThat(status("/api/v1/accounts/ACC-000003", "celine")).as("Alexandre's account").isEqualTo(403);
        assertThat(status("/api/v1/accounts/ACC-000003", "alexandre")).isEqualTo(200);
    }

    @Test
    void customer_should_not_list_all_accounts() throws Exception {
        assertThat(status("/api/v1/accounts", "celine")).isEqualTo(403);
    }

    @Test
    void back_office_should_read_any_account_but_has_no_personal_accounts() throws Exception {
        assertThat(status("/api/v1/accounts", "agent")).isEqualTo(200);
        assertThat(status("/api/v1/accounts/ACC-000003", "agent")).isEqualTo(200);
        assertThat(status("/api/v1/me/accounts", "agent")).isEqualTo(403);
    }
}
