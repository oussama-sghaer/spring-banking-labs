# Spring Banking Labs

Hands-on labs, one per topic, that I am working through from December 2026 to March 2027 while building
[LedgerFlow](https://github.com/oussama-sghaer/ledgerflow), an open-source payments and ledger platform.
Each lab has a short course, an exercise, ready-made banking data, automated checks and my own results.

## How a lab is organised

| File | What it is |
|---|---|
| `COURSE.md` | The concepts from zero, examples, common mistakes and interview questions |
| `EXERCISE.md` | What to build, step by step, and how to know it is done |
| `assets/` | Input data (synthetic or public datasets) and fixtures |
| `checks/` | Tests that fail until the exercise is done |
| `README.md` | My results, measurements and what I learned |

How I work on each lab (branch, small commits, pull request, green pipeline):
[docs/WAY-OF-WORKING.md](docs/WAY-OF-WORKING.md).

## Progress

| # | Lab | Status | Result |
|---|---|---|---|
| L01 | CI and code quality (GitHub Actions, GitLab CI, Jenkins, SonarQube, OWASP) | ready to start | |
| L02 | API-first with OpenAPI, Keycloak security and contract tests | ready to start | |
| L03 | Kafka fundamentals, idempotent consumers, dead-letter topics | ready to start | |
| L04 | Transactional outbox and sagas with failure injection | ready to start | |
| L05 | RabbitMQ, ActiveMQ/JMS and Spring Integration | ready to start | |
| L06 | Redis: caching, rate limiting, idempotency keys | ready to start | |
| L07 | Testing toolbox: Testcontainers, Mockito, Cucumber | ready to start | |
| L08 | Spring Batch and ISO 20022 statement parsing | ready to start | |
| L09 | Oracle/PL-SQL, SQL Server, MySQL, Flyway vs Liquibase, SQL tuning | ready to start | |
| L10 | API styles: WebFlux, GraphQL, SOAP, Jakarta EE | ready to start | |
| L11 | CQRS read models with MongoDB and Elasticsearch | ready to start | |
| L12 | Kubernetes, Helm and OpenShift | ready to start | |
| L13 | Observability: Prometheus, Grafana, OpenTelemetry, ELK | ready to start | |
| L14 | Cloud: Terraform on Azure AKS, Azure Functions, Ansible, AWS ECS | ready to start | |
| L15 | Performance: load testing, JFR, virtual threads | ready to start | |
| L16 | Spring AI: natural-language search over transactions | ready to start | |

### Angular track (workspace `angular/`, one `npm ci` for all five labs)

| # | Lab | Week | Status | Result |
|---|---|---|---|---|
| A01 | Angular foundations: signals, RxJS interop, money in minor units, paged and debounced search | 2 | ready to start | |
| A02 | Typed reactive forms for payments: IBAN, async validation, problem details, idempotency | 3 | ready to start | |
| A03 | SPA security: tokens in memory, scoped interceptor, refresh, role guards, XSS, CSP | 4 | ready to start | |
| A04 | Real time and state: SSE with reconnect, NgRx SignalStore, optimistic UI | 5 | ready to start | |
| A05 | Quality: Testing Library and coverage, accessibility (axe, keyboard), i18n fr, budgets, lazy chunks, production CSP | 11 | ready to start | |

## Run

Requirements: Java 21, Docker Desktop. Each lab's `EXERCISE.md` lists its commands.

```bash
./gradlew projects        # list labs that have code
./gradlew :L03-kafka:test # run one lab's checks
```

All data in this repository is synthetic or comes from public datasets listed in each lab. No real customer data.

## Licence

MIT
