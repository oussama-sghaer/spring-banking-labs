# L13 — Observability (Prometheus, Grafana, OpenTelemetry, ELK): exercise

## Goal

Make one small payment API observable in the three ways an operations team asks for: **metrics**
(Micrometer → Prometheus → Grafana, with an alert), **traces** (OpenTelemetry → Collector → Jaeger,
across an outgoing HTTP call) and **logs** (structured JSON → Logstash → Elasticsearch), all tied
together by the same trace id.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Ports (all on 127.0.0.1): app **8093**, Prometheus **9090**, Grafana **3000** (admin/admin, local
  dummy), Jaeger UI **16686**, OTLP **4317/4318** (Collector), Elasticsearch **9202**, Logstash
  **9600**, Kibana **5601** (optional profile). None clash with the LedgerFlow stacks.
- RAM: about 3.3 GB for the stack (+1 GB Kibana), plus the app.
- Start the stack (first pull about 3 GB), then run the checks:

  ```bash
  cd labs/L13-observability && mkdir -p build/logs && docker compose up -d --wait && cd ../..   # create build/logs first, or Docker creates it as root
  ./gradlew :L13-observability:test        # 7 checks fail
  ```

- Read `COURSE.md` and `assets/README.md`. Everything in `stack/` is provided except your alert rule
  and the two dashboard panels.

## The contract

**HTTP** (app `PaymentsApplication`, port 8093, `spring.application.name=l13-payments`)

| Request | Response |
|---|---|
| `POST /api/v1/payments` `{"debitAccount","creditAccount","amountMinor","currency"}` | 201 `{"paymentId","status":"ACCEPTED"}` and header **`X-Trace-Id`** = the current trace id (32 hex); before answering, the app calls **`GET http://localhost:8093/api/v1/fx/{currency}`** through a `RestClient` built from Spring's `RestClient.Builder` (so the call is traced) |
| same with `amountMinor` ≤ 0 | 400 |
| `GET /api/v1/fx/{currency}` | 200 `{"currency","rateToEur"}` (`EUR` → 1.0; any fixed table) |
| `GET /actuator/prometheus` | Prometheus text format (no auth on this lab) |

**Metrics**: a counter `ledgerflow.payments` with tag `outcome` = `accepted` / `rejected` (Prometheus
name `ledgerflow_payments_total`), and histogram buckets for `http.server.requests`
(`management.metrics.distribution.percentiles-histogram.http.server.requests=true`).

**Traces**: OTLP over HTTP to `http://localhost:4318/v1/traces`, sampling probability 1.0, service
name `l13-payments`. The Collector forwards to Jaeger (provided `stack/otel/config.yaml`).

**Logs**: Spring Boot structured logging, **ECS** format, to the file
`labs/L13-observability/build/logs/l13-payments.log` (already in `application.yml` as `build/logs/...`: Gradle runs
the app from the lab folder), one INFO line
containing `payment accepted` per accepted payment. Logstash ships the file to index `logs-l13`.
Every line written during a request carries the trace id (Micrometer Tracing puts it in the MDC).

**Alert**: `stack/prometheus/rules/l13-alerts.yml` with an alert named **`PaymentRejectionRateHigh`**
whose expression uses `ledgerflow_payments_total` and `outcome="rejected"`.

**Dashboard**: in `stack/grafana/dashboards/l13-payments.json`, add a panel on
`ledgerflow_payments_total` (rate per outcome) and a p95 latency panel with
`histogram_quantile(0.95, ...)` over `http_server_requests_seconds_bucket`.

## Steps

1. Dependencies (Spring Boot 4.2.0, checked on Maven Central 2026-12-17): `spring-boot-starter-actuator`,
   `io.micrometer:micrometer-registry-prometheus`, `spring-boot-starter-opentelemetry` (Micrometer
   Tracing with the OpenTelemetry bridge and the OTLP exporters), and `spring-boot-starter-restclient`: in Boot 4
   the web starter no longer brings `RestClient.Builder`, and without it the app fails at startup with
   `NoSuchBeanDefinitionException: RestClient$Builder` (it still compiles). Expose `health,prometheus`.
2. The two endpoints. Inject `RestClient.Builder` (not `RestClient.create()`): only the builder Spring
   gives you is instrumented, so only then does the `traceparent` header travel to the FX call.
3. The counter with `MeterRegistry` (or `@Counted`), tagged by outcome. Look at `/actuator/prometheus`.
4. Tracing: sampling 1.0 and the OTLP traces endpoint in `application.yml` (find the exact property
   names in the Spring Boot 4.2 reference, "Tracing"; they moved in Boot 4 under `management.opentelemetry.*`;
   the old `management.otlp.tracing.*` names are deprecated). The `X-Trace-Id` header: a `OncePerRequestFilter`
   or a `HandlerInterceptor` that reads `Tracer.currentSpan().context().traceId()`. Leave the filter at the
   default (lowest) order so it runs inside the server observation; with a higher precedence than
   `ServerHttpObservationFilter`, `currentSpan()` is null. Guard against null anyway.
5. Logs: `logging.structured.format.file=ecs`, then `docker compose logs logstash` and
   `curl 'localhost:9202/logs-l13/_search?pretty&size=1'`. Find the trace id field in the document (Boot 4.2's
   ECS writer puts it in a top-level `traceId` field, with `spanId`, `service.name`, `log.level`, `message`).
6. The alert rule (`for: 1m`, a `rate(...[5m])` ratio of rejected to all), then
   `curl -X POST localhost:9090/-/reload`. Look at http://localhost:9090/alerts.
7. The two Grafana panels (edit the JSON file, then reload the provisioned dashboards:
   `curl -u admin:admin -X POST localhost:3000/api/admin/provisioning/dashboards/reload`; on Docker Desktop the
   file watcher may not see edits through the bind mount. Or build them in the UI and copy the JSON back:
   `allowUiUpdates` is on).
8. Run the checks until 7/7 pass. Then click from a Grafana panel to Jaeger (Explore → Jaeger → trace id).

## Done when

- [ ] `./gradlew :L13-observability:test` passes: 7 checks, 0 failures.
- [ ] `README.md` explains in your words: the three pillars and which question each answers, counter
      vs gauge vs histogram (and why p95 needs a histogram, not an average), how the trace id travels
      from the payment to the FX call (`traceparent`), why the Collector sits between app and Jaeger,
      and what high-cardinality labels would do to Prometheus (never `paymentId` as a tag).
- [ ] A Grafana screenshot (both panels) and a Jaeger screenshot of one trace in README.md.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| p95 latency of POST /api/v1/payments under a 60 s loop | Your Grafana panel (`hey -z 60s -m POST ...`) |
| Overhead of tracing | p95 with sampling 1.0 vs 0.0 (same loop) |
| Log-to-search delay | Time from the request to the document in `logs-l13` |
| Prometheus series count | `count({__name__=~".+"})` before and after your metric |

## Stretch goals

- Exemplars: link a latency bucket to a trace id in Grafana (`management.prometheus.metrics.export` + Grafana exemplars).
- Replace the Logstash file input with OTLP logs (`management.opentelemetry.logging...`) through the Collector to Elasticsearch.
- Tempo instead of Jaeger, Loki instead of ELK: the Grafana-native "LGTM" stack, and compare.
- An SLO: 99 % of payments under 300 ms over 30 days, with a burn-rate alert.

## How to verify

The checks start red. With the stack up, expected first failure:
`ObservabilityCheck > payment_answers_201_with_a_w3c_trace_id() FAILED ... expected: 201 but was: 404`
(the app has no endpoint yet); the alert and dashboard checks fail on the missing rule and panels.
If they fail with "does not answer: start the stack first", run `docker compose up -d --wait` in the lab folder.
