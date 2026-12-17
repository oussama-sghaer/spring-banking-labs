package io.github.oussamasghaer.labs.l15;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** L15 checks 4-6: your k6 script (k6/statement.js) is an open-model test with SLO thresholds, and the app meets them. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class K6Check {

    static final String K6_IMAGE = "grafana/k6:2.4.0";
    static final Path SCRIPT = Path.of("k6/statement.js");
    static final Path SUMMARY = Path.of("build/perf/summary.json");
    static final ObjectMapper JSON = new ObjectMapper();

    @LocalServerPort
    int port;

    @Test
    @Order(4)
    @DisplayName("4. the k6 script is an open model (arrival rate >= 300/s for >= 20 s) with SLO thresholds")
    void k6_script_is_an_open_model_with_slo_thresholds() {
        JsonNode options = JSON.readTree(k6("inspect", "/scripts/statement.js"));
        JsonNode scenario = options.path("scenarios").properties().stream().map(e -> e.getValue()).findFirst().orElse(null);
        assertThat(scenario).as("a scenario in options.scenarios (k6 inspect: %s)", options).isNotNull();
        assertThat(scenario.path("executor").asString()).as("executor").isEqualTo("constant-arrival-rate");
        double perSecond = scenario.path("rate").asDouble() / seconds(scenario.path("timeUnit").asString("1s"));
        assertThat(perSecond).as("iterations per second").isGreaterThanOrEqualTo(300);
        assertThat(seconds(scenario.path("duration").asString("0s"))).as("duration in seconds").isGreaterThanOrEqualTo(20);
        String latency = options.path("thresholds").path("http_req_duration").toString();
        Matcher p95 = Pattern.compile("p\\(95\\)\\s*<\\s*(\\d+(\\.\\d+)?)").matcher(latency);
        assertThat(p95.find()).as("a p(95)<N threshold on http_req_duration (got %s)", latency).isTrue();
        assertThat(Double.parseDouble(p95.group(1))).as("p(95) threshold in ms").isLessThanOrEqualTo(500);
        assertThat(options.path("thresholds").has("http_req_failed")).as("http_req_failed threshold").isTrue();
        assertThat(options.path("thresholds").has("checks")).as("checks threshold").isTrue();
    }

    @Test
    @Order(5)
    @DisplayName("5. the k6 run against the app meets its thresholds")
    void k6_run_meets_its_thresholds() throws Exception {
        Files.createDirectories(SUMMARY.getParent());
        Files.deleteIfExists(SUMMARY);
        for (int i = 0; i < 5; i++) {
            Load.concurrent(port, 200);                               // warm-up: JIT, connection pool, virtual-thread scheduler
        }
        String output = k6("run", "--quiet", "--summary-export=/out/summary.json",
                "-e", "BASE_URL=http://host.docker.internal:" + port, "/scripts/statement.js");
        assertThat(SUMMARY).as("k6 summary export (k6 output tail: %s)", tail(output)).exists();
        long requests = JSON.readTree(SUMMARY.toFile()).path("metrics").path("http_reqs").path("count").asLong();
        assertThat(requests).as("HTTP requests sent by your script").isPositive();
    }

    @Test
    @Order(6)
    @DisplayName("6. the summary records p95, throughput and no failed requests")
    void summary_records_p95_throughput_and_no_failures() throws Exception {
        assertThat(SUMMARY).as("check 5 writes it").exists();
        JsonNode metrics = JSON.readTree(SUMMARY.toFile()).path("metrics");
        assertThat(metrics.path("http_req_duration").has("p(95)")).as("p(95) of http_req_duration").isTrue();
        assertThat(metrics.path("iterations").path("count").asLong()).as("iterations").isGreaterThanOrEqualTo(5_000);
        assertThat(metrics.path("http_req_failed").path("value").asDouble(1)).as("failed request rate").isZero();
    }

    /** Runs k6 once in a container with the script copied in and build/perf mounted at /out; returns its logs. */
    private String k6(String... command) {
        try (GenericContainer<?> k6 = new GenericContainer<>(K6_IMAGE)
                .withCopyFileToContainer(MountableFile.forHostPath(SCRIPT), "/scripts/statement.js")
                .withFileSystemBind(SUMMARY.getParent().toAbsolutePath().toString(), "/out")
                .withExtraHost("host.docker.internal", "host-gateway")   // the app runs on the host, in the test JVM
                .withCommand(command)
                .withStartupCheckStrategy(new OneShotStartupCheckStrategy().withTimeout(Duration.ofMinutes(3)))) {
            k6.start();
            return k6.getLogs(org.testcontainers.containers.output.OutputFrame.OutputType.STDOUT);
        } catch (RuntimeException e) {
            fail("k6 %s failed (exit code != 0: a threshold crossed, or a script error). Run it by hand, see EXERCISE.md. Cause: %s",
                    command[0], rootMessage(e));
            return "";
        }
    }

    private static double seconds(String duration) {
        if (duration.endsWith("ms")) {
            return Double.parseDouble(duration.replace("ms", "")) / 1000;
        }
        double value = Double.parseDouble(duration.substring(0, duration.length() - 1));
        return switch (duration.charAt(duration.length() - 1)) {
            case 'm' -> value * 60;
            case 'h' -> value * 3600;
            default -> value;
        };
    }

    private static String tail(String text) {
        return text.length() > 600 ? text.substring(text.length() - 600) : text;
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t.getMessage();
    }
}
