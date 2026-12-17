# L13 assets

This lab needs no data files: its input is **traffic you generate** against your own app and the provided
observability stack.

| Path | What |
|---|---|
| `docker-compose.yml` | The stack: Prometheus 9090, Grafana 3000 (`admin`/`admin`, local dummy), Jaeger 16686, OpenTelemetry Collector 4317/4318, Elasticsearch 9202, Logstash 9600; Kibana 5601 with `--profile kibana` |
| `stack/prometheus/prometheus.yml` | Scrapes `host.docker.internal:8093/actuator/prometheus` every 5 s and loads `stack/prometheus/rules/*.yml` (you write the rule file) |
| `stack/otel/config.yaml` | Collector: OTLP in (gRPC + HTTP) → batch → Jaeger |
| `stack/logstash/pipeline/l13.conf` | Reads `build/logs/*.log` as JSON lines into the index `logs-l13` |
| `stack/grafana/` | Provisioned data sources (Prometheus, Jaeger) and the dashboard `l13-payments.json` you complete |
| `checks/` | The 7 acceptance checks (`Stack` = URLs and polling helpers) |

Where the app writes its log file: `labs/L13-observability/build/logs/l13-payments.log` (`build/logs/...` relative to the lab folder, set in
`application.yml`), mounted read-only into Logstash as `/logs`.
