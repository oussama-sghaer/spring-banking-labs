package io.github.oussamasghaer.labs.l02;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;

import com.jayway.jsonpath.JsonPath;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

/** One Keycloak for all checks, with the lab realm imported, and helpers to get real tokens. */
final class LabStack {

    static final String PASSWORD = "lab02-password";

    @SuppressWarnings("resource")
    static final GenericContainer<?> KEYCLOAK = new GenericContainer<>("quay.io/keycloak/keycloak:26.8.3")
            .withCommand("start-dev", "--import-realm", "--health-enabled=true")
            .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
            .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", "admin")
            .withCopyFileToContainer(MountableFile.forHostPath(Path.of("keycloak/ledgerflow-realm.json")),
                    "/opt/keycloak/data/import/ledgerflow-realm.json")
            .withExposedPorts(8080, 9000)
            .waitingFor(Wait.forHttp("/health/ready").forPort(9000).withStartupTimeout(Duration.ofMinutes(3)));

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    static {
        KEYCLOAK.start();
    }

    private LabStack() {
    }

    static String issuer() {
        return "http://localhost:" + KEYCLOAK.getMappedPort(8080) + "/realms/ledgerflow";
    }

    /** Points the application at the test Keycloak, the way application.yml points it at the compose one. */
    static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", LabStack::issuer);
    }

    static String token(String username) throws Exception {
        String form = "grant_type=password&client_id=ledgerflow-portal&username=" + username
                + "&password=" + URLEncoder.encode(PASSWORD, StandardCharsets.UTF_8);
        var request = HttpRequest.newBuilder(URI.create(issuer() + "/protocol/openid-connect/token"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build();
        var response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException("token for " + username + " failed: " + response.body());
        }
        return JsonPath.read(response.body(), "$.access_token");
    }

    static HttpResponse<String> get(int port, String path, String bearer) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
        if (bearer != null) {
            builder.header("Authorization", "Bearer " + bearer);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
