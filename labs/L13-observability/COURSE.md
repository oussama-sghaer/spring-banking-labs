# L13 — Observability (Prometheus, Grafana, OpenTelemetry, ELK): course

> Read this before EXERCISE.md. Time: about 4 hours of reading and trying the examples.
> Tools: Spring Boot 4.2 (Micrometer 1.16, Micrometer Tracing, OpenTelemetry), Prometheus 3.17,
> Grafana 13.3, OpenTelemetry Collector 0.167, Jaeger 2.23, Elasticsearch + Logstash 9.5.

## 1. Why it exists

At 02:00 a payment provider times out and 3 % of SEPA payments fail. The questions arrive in this
order: *is something wrong?* (an alert on the rejection rate), *where?* (which service, which call:
a trace), *why?* (the log lines of that exact payment). A bank also has to prove service levels to the
regulator and to clients (DORA in the EU requires ICT incident detection and reporting), so it needs
numbers, not impressions.

**Observability** is the ability to answer new questions about a running system from the outside,
using three kinds of signals: **metrics** (cheap numbers over time), **traces** (the path of one
request through services) and **logs** (detailed events). The skill employers look for is
connecting them: from a latency spike on a dashboard, to a slow trace, to its log lines.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Metric, time series | A named number sampled over time; each label combination is its own series |
| Counter / gauge / histogram | Only goes up (requests) / goes up and down (queue size) / counts values in buckets (latency) |
| Label (tag) cardinality | Number of distinct label values; every combination costs memory in Prometheus |
| Scrape | Prometheus pulls `/actuator/prometheus` from each target every interval |
| PromQL | Prometheus' query language: `rate()`, `sum by()`, `histogram_quantile()` |
| Recording / alerting rule | A query precomputed into a new series / a query that fires an alert when true for `for:` |
| Span / trace | One timed operation / the tree of spans of one request, sharing a trace id |
| Context propagation | Passing the trace id to the next service, in HTTP with the W3C `traceparent` header |
| OTLP | OpenTelemetry Protocol: how apps send traces, metrics and logs (gRPC 4317, HTTP 4318) |
| Collector | OpenTelemetry's agent/gateway: receives, processes (batch, sample, scrub) and exports signals |
| Sampling | Keeping only part of the traces (head-based: decided at the start; tail-based: after seeing the whole trace) |
| Structured logging, ECS | Logs as JSON with fixed field names; ECS = Elastic Common Schema (`@timestamp`, `log.level`, `service.name` ...; Boot writes the trace id as `traceId`) |
| MDC | Mapped Diagnostic Context: per-thread key-values added to every log line (trace and span ids) |
| SLI / SLO / SLA | What you measure (p95 latency) / the target (99 % < 300 ms) / the contract with penalties |
| RED / USE | Rate, Errors, Duration (services) / Utilization, Saturation, Errors (resources) |

## 3. How it works

```mermaid
flowchart LR
    subgraph app[l13-payments :8093]
      C[controller] -->|RestClient from the builder<br/>traceparent header| F[/api/v1/fx/]
      M[Micrometer MeterRegistry]
      T[Micrometer Tracing<br/>OTel bridge]
      L[Logback ECS JSON<br/>+ MDC traceId]
    end
    P[(Prometheus :9090)] -->|scrape /actuator/prometheus every 5 s| M
    T -->|OTLP HTTP :4318| OC[OTel Collector] -->|OTLP| J[(Jaeger :16686)]
    L -->|build/logs/*.log| LS[Logstash] --> ES[(Elasticsearch :9202<br/>index logs-l13)]
    G[Grafana :3000] --> P
    G --> J
    P -->|rules| A[alerts]
```

### 3.1 Metrics with Micrometer and Prometheus

Micrometer is to metrics what SLF4J is to logs: one API, many back ends. Spring Boot auto-instruments
HTTP server and client requests, JVM memory and GC, thread pools, HikariCP, Kafka clients and more.
With `micrometer-registry-prometheus`, `/actuator/prometheus` serves all of it in Prometheus' text format;
Prometheus **pulls** it on a schedule and stores each series.

Naming: Micrometer `ledgerflow.payments` with tag `outcome` becomes `ledgerflow_payments_total{outcome="accepted"}`
(dots to underscores, `_total` for counters, base units in seconds and bytes).

**Why histograms for latency:** an average hides the slow tail; percentiles computed inside each
instance cannot be added across instances. Histogram **buckets** can be summed across instances,
then `histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket[5m])))` gives a
fleet-wide p95.

**Cardinality**: each distinct label combination is a new series held in memory. `outcome` has 2
values: fine. `paymentId` or `customerId` as a label creates millions of series and takes Prometheus
down. Identifiers belong in traces and logs, never in metric labels.

### 3.2 Traces with OpenTelemetry

A **trace** is a tree of **spans**. Spring Boot creates a server span per incoming request and a
client span per outgoing call made through instrumented clients (`RestClient.Builder`,
`WebClient.Builder`, `RestTemplateBuilder`, Kafka templates with observation enabled). The client adds
the W3C header `traceparent: 00-<trace-id 32 hex>-<span-id 16 hex>-01` and the receiving service
continues the same trace. In Spring Boot 4, `spring-boot-starter-opentelemetry` brings Micrometer
Tracing with the OpenTelemetry bridge and the OTLP exporter.

The app sends spans to a **Collector**, not straight to Jaeger: the Collector batches, retries,
samples (tail-based sampling keeps all error traces and 1 % of the rest), scrubs personal data, and
lets you change back ends (Jaeger, Tempo, a vendor) without touching the apps.

### 3.3 Logs: structured, correlated, shipped

Spring Boot 3.4+ writes **structured logs** without extra libraries: `logging.structured.format.console`
or `.file` = `ecs`, `logstash` or `gelf`. With tracing on, the MDC holds the trace and span ids, so every
line logged during a request carries them. A shipper (Logstash, Filebeat, Fluent Bit, or the OTel
Collector) reads the lines and sends them to Elasticsearch. In Kubernetes, apps log JSON to stdout and
a node agent collects container logs: never write log files inside containers in production.

**ELK** = Elasticsearch (store and search) + Logstash (ingest and transform) + Kibana (UI). Banks keep
ELK or Splunk for logs because of retention and audit needs, while metrics often move to Prometheus.

### 3.4 Alerts and dashboards

Alert on **symptoms users feel** (error rate, latency SLO burn), not on causes (CPU 80 %). A rule:

```yaml
groups:
  - name: payments
    rules:
      - alert: PaymentRejectionRateHigh
        expr: |
          sum(rate(ledgerflow_payments_total{outcome="rejected"}[5m]))
            / sum(rate(ledgerflow_payments_total[5m])) > 0.05
        for: 1m
        labels: { severity: page }
        annotations: { summary: "More than 5 % of payments rejected for 1 minute" }
```

Prometheus evaluates rules and sends firing alerts to Alertmanager (grouping, silencing, routing to
on-call). Grafana dashboards are JSON: keep them in git and **provision** them, as this lab does.

## 4. Annotated examples

### 4.1 A counter with a tag

```java
private final Counter accepted;
private final Counter rejected;

PaymentController(MeterRegistry registry, RestClient.Builder builder) {
    this.accepted = Counter.builder("ledgerflow.payments").tag("outcome", "accepted")
            .description("Payments by outcome").register(registry);
    this.rejected = Counter.builder("ledgerflow.payments").tag("outcome", "rejected").register(registry);
    this.fx = builder.baseUrl("http://localhost:8093").build();      // instrumented: propagates traceparent
}
```

### 4.2 Configuration (property names: check the Boot 4.2 reference, they moved in Boot 4)

```yaml
management:
  endpoints.web.exposure.include: health,prometheus
  metrics.distribution.percentiles-histogram.http.server.requests: true
  tracing.sampling.probability: 1.0            # 100 % in a lab; 1-10 % (or tail sampling) in production
  opentelemetry.tracing.export.otlp.endpoint: http://localhost:4318/v1/traces   # Boot 4.2 name (old: management.otlp.tracing.endpoint)
logging:
  structured.format.file: ecs
```

### 4.3 The trace id in a response header

```java
@Component
class TraceIdHeaderFilter extends OncePerRequestFilter {
    private final Tracer tracer;                       // io.micrometer.tracing.Tracer
    TraceIdHeaderFilter(Tracer tracer) { this.tracer = tracer; }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        Span span = tracer.currentSpan();
        if (span != null) {
            res.setHeader("X-Trace-Id", span.context().traceId());   // set before the body is written
        }
        chain.doFilter(req, res);
    }
}
```

The server observation must already be open when this filter runs: give it an order after
`ServerHttpObservationFilter` (Spring Boot registers it with a high precedence), or set the header in
the controller.

### 4.4 PromQL you will use

```promql
sum by (outcome) (rate(ledgerflow_payments_total[1m]))                                  # payments/s per outcome
histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket{uri="/api/v1/payments"}[5m])))
sum(rate(http_server_requests_seconds_count{status=~"5.."}[5m])) / sum(rate(http_server_requests_seconds_count[5m]))
```

### 4.5 Looking around

```bash
curl -s localhost:8093/actuator/prometheus | grep ledgerflow
curl -s 'localhost:9090/api/v1/targets' | grep -o '"health":"[a-z]*"'
curl -s "localhost:16686/api/traces/<traceId>" | head -c 400
curl -s 'localhost:9202/logs-l13/_search?pretty&size=1&sort=@timestamp:desc'
```

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| IDs as metric labels | Cardinality explosion, Prometheus out of memory | IDs in traces/logs only; bounded label values |
| Averages for latency | The slow 5 % are invisible | Histograms + `histogram_quantile` |
| `new RestTemplate()` / `RestClient.create()` | Calls not traced, the trace breaks at the service boundary | Use Spring's builders |
| No `spring-boot-starter-restclient` in Boot 4 | Startup fails: no `RestClient.Builder` bean | Add the starter; the web starter no longer brings it |
| 100 % sampling in production | Cost and overhead | 1-10 % head sampling or tail sampling in the Collector |
| Plain-text logs | Cannot filter by field, no trace correlation | Structured JSON (ECS) with trace ids |
| Personal data in logs/spans (IBAN, names) | GDPR breach, logs become regulated data | Log ids, mask or drop attributes in the Collector |
| Alerting on causes (CPU) | Pages at night for nothing, alert fatigue | Alert on user-facing symptoms and SLO burn rate |
| Dashboards edited by hand in production | Lost on redeploy, no review | Dashboards as code, provisioned |
| Actuator endpoints public | Leaks internals (env, heap dumps) | Expose only `health`/`prometheus`, protect or move to a management port |

## 6. Interview questions

1. **What are the three pillars of observability, and how do you connect them?** Metrics, traces, logs; connect them with the trace id in logs and exemplars on metrics, and links in Grafana.
2. **Counter, gauge, histogram, summary?** Counter only increases; gauge is a current value; histogram counts observations in buckets (aggregatable); summary computes quantiles client-side (not aggregatable across instances).
3. **How do you compute p95 latency across 10 instances?** Sum the histogram bucket rates by `le` across instances, then `histogram_quantile(0.95, ...)`.
4. **Why is high cardinality dangerous?** Each label combination is a separate series in memory and on disk; unbounded labels (ids) explode it.
5. **Pull (Prometheus) vs push (OTLP)?** Pull: Prometheus controls the rate and sees targets down; push: works for short-lived jobs and through firewalls; OTLP metrics can be pushed to a Collector or to Prometheus' OTLP receiver.
6. **How does a trace cross from one service to another?** The client instrumentation injects `traceparent`; the server extracts it and continues the trace. Messaging does the same in Kafka/RabbitMQ headers.
7. **Why an OpenTelemetry Collector?** Decouples apps from back ends; batching, retries, tail sampling, PII scrubbing, routing to several back ends.
8. **Head vs tail sampling?** Head decides at the first span (cheap, may drop the interesting errors); tail decides after the trace completes (keeps errors and slow traces, needs a stateful Collector).
9. **What makes a good alert?** User-visible symptom, actionable, with a runbook link, `for:` to avoid flapping, routed by severity; SLO burn-rate alerts over raw thresholds.
10. **How do you keep logs useful and compliant in a bank?** Structured JSON, correlation ids, levels used consistently, no personal data or secrets, retention per policy, central search with access control and audit.

## 7. Further reading (in this order)

1. Spring Boot reference, "Observability", "Metrics", "Tracing": https://docs.spring.io/spring-boot/reference/actuator/observability.html
2. Spring Boot reference, "Structured logging": https://docs.spring.io/spring-boot/reference/features/logging.html#features.logging.structured
3. Micrometer documentation (concepts, naming, histograms): https://docs.micrometer.io/micrometer/reference/
4. Prometheus docs, "Querying basics" and "Histograms and summaries": https://prometheus.io/docs/prometheus/latest/querying/basics/ and https://prometheus.io/docs/practices/histograms/
5. OpenTelemetry concepts (signals, context propagation, Collector): https://opentelemetry.io/docs/concepts/
6. W3C Trace Context: https://www.w3.org/TR/trace-context/
7. Jaeger documentation (v2): https://www.jaegertracing.io/docs/latest/
8. Elastic Common Schema and Logstash docs: https://www.elastic.co/docs/reference/ecs and https://www.elastic.co/docs/reference/logstash
9. Google SRE book, "Monitoring Distributed Systems" and "Service Level Objectives": https://sre.google/sre-book/table-of-contents/
