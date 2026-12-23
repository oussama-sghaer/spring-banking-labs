# L10 — API styles (WebFlux, GraphQL, SOAP, Jakarta EE): exercise

## Goal

Serve the same ten accounts four ways: a reactive REST API with WebFlux, a GraphQL API with Spring
for GraphQL, a contract-first SOAP service with Spring-WS, and a JAX-RS resource on Open Liberty
(Jakarta EE, no Spring). Then explain when you would pick each one.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Ports: reactive app **8086**, SOAP app **8087**, Open Liberty **9086** (compose, container port 9080).
  The checks use random ports and their own Liberty container. None of them clash with the LedgerFlow
  stack (8080–8085, 8180).
- RAM: about 300 MB per Spring app, 512 MB for Liberty; about 1.5 GB while the checks run.
- Docker Desktop must be running. The first check run pulls
  `icr.io/appcafe/open-liberty:26.0.0.11-full-java21-openj9-ubi-minimal` (about 1 GB, one time).
- Read `COURSE.md` and `assets/README.md`.
- Run the checks: `./gradlew :L10-api-styles:test`. 13 checks fail.

## The contract

Both Spring apps read `accounts.csv` and `transactions.csv` from the folder in the property
**`lab.assets-dir`** (the checks set it to the absolute path of `assets/`). Balance = sum of the
account's `amount_minor`; transactions are always in file order (oldest first).

**1. WebFlux** — `ReactiveApiApplication` (package `...l10.reactive`, reactive web stack):

| Request | Response |
|---|---|
| `GET /api/v1/accounts/{accountId}` | 200 JSON `{"accountId","iban","currency","balanceMinor","transactionCount"}`; 404 if unknown |
| `GET /api/v1/accounts/{accountId}/transactions` with `Accept: application/x-ndjson` | 200, `Content-Type: application/x-ndjson`, one JSON object per line `{"transactionId","bookedAt","type","amountMinor","currency"}`; 404 if unknown |

**2. GraphQL** — same app, `POST /graphql`, schema `src/main/resources/graphql/accounts.graphqls`
(provided; keep the names). `account(id)` returns `null` (no `errors`) for an unknown id.
`transactions(first, after)`: `after` is the id of the last transaction already seen.

**3. SOAP 1.1** — `SoapApplication` (package `...l10.soap`, servlet stack):

| Item | Value |
|---|---|
| Endpoint | `POST /ws`, `Content-Type: text/xml`, document/literal |
| Contract | `src/main/resources/ws/balance.wsdl` + `balance-types.xsd` (provided), namespace `https://ledgerflow.example/ws/balance` |
| WSDL | `GET /ws/balance.wsdl` |
| Unknown account | SOAP fault, `faultcode` `…:Client`, `faultstring` contains the account id |
| Request that breaks the XSD (`accountId` not `ACC-` + 6 digits) | SOAP fault `…:Client` from a `PayloadValidatingInterceptor` (fault string contains "validation"); your endpoint is never called |

**4. Jakarta EE JAX-RS on Open Liberty** — classes in `src/jakarta/java/...l10.jakarta` (only the
Jakarta EE 11 Web Profile API on the classpath), packed into `build/liberty/ledger.war` by
`./gradlew :L10-api-styles:jakartaWar` (with `accounts.csv` and `transactions.csv` at the classpath
root), run with `liberty/server.xml` (provided: `restfulWS-4.0`, `jsonb-3.0`, `cdi-4.1`, context
root `/ledger`):

| Request | Response |
|---|---|
| `GET /ledger/api/accounts/{accountId}/balance` | 200 JSON `{"accountId","balanceMinor","currency"}`; 404 if unknown |

## Steps

1. Dependencies in `build.gradle.kts`: `spring-boot-starter-graphql`, `spring-boot-starter-webservices`
   and `wsdl4j:wsdl4j:1.6.3` (checked on Maven Central 2026-12-17; Spring-WS needs it to serve WSDLs).
   Optional: JAXB code generation from the XSD (see COURSE.md 4.4); DOM or `@XmlRootElement` classes
   written by hand are fine too.
2. A small read-only store over the two CSV files (shared by both Spring apps or one per app: your
   choice, write why in README.md). Load once at start-up.
3. WebFlux: a `@RestController` (or a `RouterFunction`) returning `Mono`/`Flux`. Unknown account →
   404 through `ResponseStatusException` or your own handler, not a 200 with an empty body.
4. GraphQL: a `@Controller` with `@QueryMapping` for the two queries and `@SchemaMapping` for
   `Account.balance` and `Account.transactions`. Look at the start-up log: Spring for GraphQL prints
   unmapped fields. Try http://localhost:8086/graphiql.
5. SOAP: `spring.webservices.path=/ws`, `spring.webservices.wsdl-locations=classpath:/ws`, an
   `@Endpoint` with `@PayloadRoot(namespace = …, localPart = "GetBalanceRequest")`, an exception
   annotated `@SoapFault(faultCode = FaultCode.CLIENT)`, and a `WsConfigurer` bean that adds a
   `PayloadValidatingInterceptor` for `balance-types.xsd`. Do **not** put `@EnableWs` on it: in
   Spring Boot that switches off the whole Spring-WS auto-configuration, including the `/ws` servlet.
6. Jakarta: `@ApplicationPath("/api")` application class and a `@Path("/accounts/{accountId}/balance")`
   resource; unknown account → `NotFoundException`. Read the CSVs with `getResourceAsStream("/accounts.csv")`.
   Run it: `./gradlew :L10-api-styles:jakartaWar` then `docker compose up -d` and curl port 9086.
7. Run the checks until they pass.

## Done when

- [ ] `./gradlew :L10-api-styles:test` passes: 13 checks (WebFlux 3, GraphQL 4, SOAP 4, Jakarta 2), 0 failures.
- [ ] `README.md` explains in your words: the same "balance of ACC-000003" call in each style (request,
      response, error), what the reactive version buys you here and what it does not, why the GraphQL
      `transactions` field is not an N+1 problem with ten accounts but would be with 10,000, and
      what Liberty's `featureManager` does that Spring Boot does with starters.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Payload size for "balance of ACC-000003" | `curl -s … \| wc -c` for REST, GraphQL (only `balance { amountMinor }`) and the SOAP envelope |
| Start-up time | Each app's "Started … in" log line; Liberty's `CWWKF0011I` line minus container start |
| Latency, 1,000 sequential calls | `hey` or a loop of `curl -w "%{time_total}"`; p50 per style |
| Memory | `jcmd <pid> GC.heap_info` (Spring apps) and `docker stats` (Liberty) after the 1,000 calls |

## Stretch goals

- WebFlux: stream with `Flux.interval` back-pressure (`limitRate`), and show with `curl -N` that lines
  arrive one by one.
- GraphQL: a `@BatchMapping` for `Account.balance` and a count of store calls before/after for `accountsByCustomer`.
- GraphQL: replace `Int` amounts by a `Long` scalar (`com.graphql-java:graphql-java-extended-scalars`) and explain why money is not `Float`.
- SOAP: generate JAXB classes from the XSD with a Gradle task (`xjc`) and switch the endpoint to them.
- Jakarta: add MicroProfile OpenAPI (`mpOpenAPI`) and look at `/openapi/ui`; run the WAR with the Liberty
  Gradle plugin (`io.openliberty.tools:liberty-gradle-plugin`, `libertyDev`) for hot reload.

## How to verify

The checks start red. Expected first failures:
`WebFluxCheck > account_summary_comes_from_the_assets() FAILED ... expected: 200 but was: 404`,
`GraphQlCheck > ... [POST /graphql: {..."status":404...}]`, `SoapCheck > ... expected: 200 but was: 404`,
and `JakartaRestCheck > balance_resource_answers_on_open_liberty() FAILED ... expected: 200 but was: 404`
(Liberty starts, but the WAR has no JAX-RS application yet).
