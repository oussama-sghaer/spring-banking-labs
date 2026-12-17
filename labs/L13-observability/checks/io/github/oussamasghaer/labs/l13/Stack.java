package io.github.oussamasghaer.labs.l13;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.function.Predicate;

/** URLs of the compose stack (docker compose up -d --wait in labs/L13-observability) and a small polling HTTP client. */
final class Stack {

    static final String APP = "http://localhost:8093";
    static final String PROMETHEUS = "http://localhost:9090";
    static final String GRAFANA = "http://localhost:3000";
    static final String JAEGER = "http://localhost:16686";
    static final String ELASTICSEARCH = "http://localhost:9202";
    static final String COLLECTOR_OTLP_HTTP = "http://localhost:4318";

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    private Stack() {
    }

    static HttpResponse<String> get(String url) {
        return send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET().build());
    }

    static HttpResponse<String> getAsGrafanaAdmin(String url) {
        String basic = Base64.getEncoder().encodeToString("admin:admin".getBytes(StandardCharsets.UTF_8));   // local dummy
        return send(HttpRequest.newBuilder(URI.create(url)).header("Authorization", "Basic " + basic).GET().build());
    }

    static HttpResponse<String> postJson(String url, String json) {
        return send(HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build());
    }

    /** Polls url until the body satisfies done; fails with the last body seen. */
    static String await(String url, Predicate<String> done, Duration timeout, String what) throws InterruptedException {
        Instant end = Instant.now().plus(timeout);
        String last = null;
        while (Instant.now().isBefore(end)) {
            HttpResponse<String> r = get(url);
            last = r == null ? "(no answer)" : r.statusCode() + " " + r.body();
            if (r != null && r.statusCode() == 200 && done.test(r.body())) {
                return r.body();
            }
            Thread.sleep(1000);
        }
        throw new AssertionError("timed out after " + timeout.toSeconds() + " s waiting for " + what + "; last answer: "
                + (last.length() > 600 ? last.substring(0, 600) + "..." : last));
    }

    static void assertStackIsUp() {
        for (String url : new String[] {PROMETHEUS + "/-/ready", GRAFANA + "/api/health", JAEGER + "/", ELASTICSEARCH + "/"}) {
            var r = get(url);
            assertThat(r).as("%s does not answer: start the stack first (cd labs/L13-observability && docker compose up -d --wait)", url)
                    .isNotNull();
        }
    }

    private static HttpResponse<String> send(HttpRequest request) {
        try {
            return HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
