package io.github.oussamasghaer.labs.l13;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;

/**
 * One scripted call, seen three ways: metrics in Prometheus, the trace in Jaeger, the log line in Elasticsearch.
 * The app runs on the fixed port 8093 because Prometheus scrapes host.docker.internal:8093.
 */
@SpringBootTest(classes = PaymentsApplication.class, webEnvironment = WebEnvironment.DEFINED_PORT)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ObservabilityCheck {

    static final String PAYMENT = """
            {"debitAccount":"ACC-000001","creditAccount":"ACC-000003","amountMinor":%d,"currency":"EUR"}""";

    static String traceId;

    @BeforeAll
    static void stackIsUp() {
        Stack.assertStackIsUp();
    }

    @Test
    @Order(1)
    void payment_answers_201_with_a_w3c_trace_id() {
        var response = Stack.postJson(Stack.APP + "/api/v1/payments", PAYMENT.formatted(2500));

        assertThat(response).isNotNull();
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        assertThat((String) JsonPath.read(response.body(), "$.status")).isEqualTo("ACCEPTED");
        traceId = response.headers().firstValue("X-Trace-Id").orElse("");
        assertThat(traceId).as("header X-Trace-Id: the current trace id, 32 lower-case hex digits").matches("[0-9a-f]{32}");
    }

    @Test
    @Order(2)
    void payment_metric_counts_accepted_and_rejected_payments() {
        for (int i = 0; i < 3; i++) {
            Stack.postJson(Stack.APP + "/api/v1/payments", PAYMENT.formatted(1000 + i));
        }
        var rejected = Stack.postJson(Stack.APP + "/api/v1/payments", PAYMENT.formatted(0));
        assertThat(rejected.statusCode()).as("amountMinor 0 is rejected").isEqualTo(400);

        String metrics = Stack.get(Stack.APP + "/actuator/prometheus").body();
        assertThat(metrics).as("/actuator/prometheus").containsPattern("(?m)^ledgerflow_payments_total\\{[^}]*outcome=\"accepted\"[^}]*} [4-9]");
        assertThat(metrics).containsPattern("(?m)^ledgerflow_payments_total\\{[^}]*outcome=\"rejected\"[^}]*} [1-9]");
        assertThat(metrics).as("latency histogram buckets for the SLO / p95 panel")
                .containsPattern("(?m)^http_server_requests_seconds_bucket\\{[^}]*uri=\"/api/v1/payments\"");
    }

    @Test
    @Order(3)
    void prometheus_scrapes_the_app() throws Exception {
        String q = URLEncoder.encode("sum(ledgerflow_payments_total{outcome=\"accepted\"})", StandardCharsets.UTF_8);
        String body = Stack.await(Stack.PROMETHEUS + "/api/v1/query?query=" + q, b -> {
            List<String> values = JsonPath.read(b, "$.data.result[*].value[1]");
            return !values.isEmpty() && Double.parseDouble(values.getFirst()) >= 4;
        }, Duration.ofSeconds(40), "Prometheus to see >= 4 accepted payments (job l13-app, host.docker.internal:8093)");
        assertThat(body).contains("success");
    }

    @Test
    @Order(4)
    void the_trace_reaches_jaeger_with_the_downstream_fx_call() throws Exception {
        assertThat(traceId).as("needs the trace id of check 1").isNotBlank();
        String body = Stack.await(Stack.JAEGER + "/api/traces/" + traceId, b -> {
            List<Object> spans = JsonPath.read(b, "$.data[0].spans[*]");
            return spans.size() >= 3;
        }, Duration.ofSeconds(40), "trace " + traceId + " with >= 3 spans in Jaeger");

        List<String> services = JsonPath.read(body, "$.data[0].processes[*].serviceName");
        assertThat(services).as("service.name of the spans").contains("l13-payments");
        List<String> kinds = JsonPath.read(body, "$.data[0].spans[*].tags[?(@.key == 'span.kind')].value");
        assertThat(kinds).as("a server span for each request and a client span for the FX call").contains("server", "client");
        List<String> operations = JsonPath.read(body, "$.data[0].spans[*].operationName");
        assertThat(String.join(" | ", operations)).as("operations in the trace").contains("/api/v1/fx");
    }

    @Test
    @Order(5)
    void the_log_line_reaches_elasticsearch_with_the_same_trace_id() throws Exception {
        assertThat(traceId).as("needs the trace id of check 1").isNotBlank();
        String body = Stack.await(Stack.ELASTICSEARCH + "/logs-l13/_search?q=%22" + traceId + "%22", b -> {
            Integer total = JsonPath.read(b, "$.hits.total.value");
            return total != null && total > 0;
        }, Duration.ofSeconds(60), "a document in index logs-l13 that contains trace id " + traceId + " (Logstash reads build/logs)");

        String hit = JsonPath.read(body, "$.hits.hits[0]._source").toString();
        assertThat(hit.toLowerCase()).as("the log line of the accepted payment").contains("payment accepted");
    }

    @Test
    @Order(6)
    void an_alert_rule_watches_the_rejection_rate() {
        String rules = Stack.get(Stack.PROMETHEUS + "/api/v1/rules?type=alert").body();
        List<String> names = JsonPath.read(rules, "$.data.groups[*].rules[*].name");
        assertThat(names).as("alert rules loaded from stack/prometheus/rules/*.yml").contains("PaymentRejectionRateHigh");
        List<String> exprs = JsonPath.read(rules, "$.data.groups[*].rules[?(@.name == 'PaymentRejectionRateHigh')].query");
        assertThat(exprs.getFirst()).contains("ledgerflow_payments_total").contains("rejected");
    }

    @Test
    @Order(7)
    void grafana_dashboard_shows_outcomes_and_p95_latency() {
        var response = Stack.getAsGrafanaAdmin(Stack.GRAFANA + "/api/dashboards/uid/l13-payments");
        assertThat(response.statusCode()).as("provisioned dashboard l13-payments").isEqualTo(200);
        List<String> exprs = JsonPath.read(response.body(), "$.dashboard.panels[*].targets[*].expr");
        String all = String.join("\n", exprs);
        assertThat(all).as("panel expressions").contains("ledgerflow_payments_total");
        assertThat(all).containsPattern("histogram_quantile\\(\\s*0\\.95");
    }
}
