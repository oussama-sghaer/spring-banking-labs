# L07 — Testing toolbox (Mockito, Testcontainers, Cucumber): exercise

## Goal

Build a small payment service that charges a fee and enforces limits, and test it three ways, each
at the right level: a fast Mockito unit test for the rules, a Testcontainers test for the SQL, and
Cucumber scenarios, written in business language, that run the whole Spring Boot app.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Ports: this lab and the LedgerFlow stack share host ports (5432–5434, 6379, 8180, 9092, 5672). Run
  `docker compose down` in the other one first, or `up` fails with "port is already allocated".
- Read `COURSE.md` and chapters 1 and 2 (`course/`). Chapter 3 belongs to steps 3 to 5, chapter 4 to step 6,
  chapter 5 to step 7. Delete your café files first (the list is in `COURSE.md`).
- Docker Desktop must be running (Testcontainers starts PostgreSQL 18).
- Run the checks: `./gradlew :L07-testing-toolbox:test`. 21 checks fail:
  - 7 HTTP checks (`PaymentRulesCheck`): `404`, there is no API yet;
  - 3 technique checks (`TestingTechniquesCheck`): your Mockito, repository and Cucumber tests do not exist yet;
  - 11 Cucumber scenarios (`PaymentFeaturesCheck`, from `features/payments/*.feature`):
    `Please annotate a glue class with some context configuration`, there is no step definition yet.
- `checks/.../PostgresTestBase.java` is the Testcontainers base class you extend. Do not change
  anything in `checks/` or `features/`.
- `docker compose up -d` here starts PostgreSQL on `localhost:5434` for running the app by hand.

## The contract

**HTTP**

| Call | Answer |
|---|---|
| `POST /api/v1/payments` `{"debtorAccount","creditorAccount","amountMinor","currency","scheme"}` | `201 {"paymentId","status","feeMinor","reason", ...}` (rejected payments are stored too: still `201`, `status` = `REJECTED`) |
| same, with `amountMinor` ≤ 0, `currency` other than `EUR`, unknown `scheme` or a missing field | `400` |
| `GET /api/v1/payments/{paymentId}` | `200` with the same body, `404` if unknown |

**Rules** (amounts in minor units, EUR cents)

| Rule | Result |
|---|---|
| `scheme` `SEPA` | fee 0 |
| `scheme` `INSTANT` | fee 50; above 1,500,000 (15,000.00 EUR) → `REJECTED`, reason `INSTANT_LIMIT`, fee 0 |
| `scheme` `SWIFT` | fee = amount / 1000 rounded half up, at least 500, at most 2,500 |
| Daily limit per `debtorAccount` | accepted amounts of the current UTC day + this amount > 5,000,000 → `REJECTED`, reason `DAILY_LIMIT`, fee 0. Rejected payments do not count. Exactly 5,000,000 is allowed |
| Order | the instant cap is checked first, then the daily limit |

**Table the checks read** (create it with Flyway): `payment(id, debtor_account, ..., status, ...)`,
one row per `POST` that returned `201`.

**Tests the technique checks look for** (in `src/test/java`, any package under `io.github.oussamasghaer.labs.l07`)

| Check | Needs |
|---|---|
| Mockito | a class with a `@Mock` field, no Spring test annotation, at least 4 `@Test`/`@ParameterizedTest` methods |
| Testcontainers | a `@JdbcTest` (or `@DataJdbcTest`/`@DataJpaTest`) class that extends `PostgresTestBase` (or owns a `PostgreSQLContainer`), at least 2 tests |
| Cucumber | exactly one `@CucumberContextConfiguration` + `@SpringBootTest` class, and at least 5 `@Given`/`@When`/`@Then` methods |

## Steps

1. Add to `build.gradle.kts`: `spring-boot-starter-jdbc` (or `-data-jdbc`), `spring-boot-starter-flyway`,
   `org.flywaydb:flyway-database-postgresql`, `runtimeOnly("org.postgresql:postgresql")`, and for
   the test slice `testImplementation("org.springframework.boot:spring-boot-starter-jdbc-test")`
   (Spring Boot 4 moved each test slice into its own module: `@JdbcTest` lives in
   `org.springframework.boot.jdbc.test.autoconfigure`).
2. **Red first.** Write the Mockito unit test for a `FeeAndLimitService` (or your own name) that
   takes a repository and a `java.time.Clock`. Mock the repository, use `Clock.fixed(...)`. Cover at
   least: SEPA free, instant cap, daily limit crossed, SWIFT min/max. Watch it fail, then write the
   service until it passes. Use `verifyNoInteractions` to prove the instant cap is checked before the
   database is read.
3. `V1__payment.sql`, then the repository (`JdbcClient` is enough): `save`, `findById`, and
   `sumAcceptedOn(debtorAccount, LocalDate)`.
4. Write the repository test: `@JdbcTest`, `@AutoConfigureTestDatabase(replace = NONE)` (it says
   clearly: keep my PostgreSQL, no embedded database), `@Import` your repository, extend
   `PostgresTestBase`. Cover the day boundary (23:59:59 counts, 00:00 the next day does not) and that
   rejected payments are not summed.
5. The controller: validation with Bean Validation, `201`/`400`/`404` as in the contract.
6. Cucumber: one `CucumberSpringConfig` class (`@CucumberContextConfiguration`,
   `@SpringBootTest(webEnvironment = RANDOM_PORT)`, extends `PostgresTestBase`), then step
   definitions for every step in `features/payments/`. Use `{bigdecimal}` for amounts, `{word}` for
   the scheme, `{string}` for the reason. Read `local.server.port` to call the real API.
7. Run everything: `./gradlew :L07-testing-toolbox:test`. Your own tests run in the same task.

## Done when

- [ ] `./gradlew :L07-testing-toolbox:test` passes: 21 checks plus your own tests, 0 failures.
- [ ] `README.md` in this folder explains in your words: what you mocked and why not the database,
      why the repository test needs a real PostgreSQL, and what the Gherkin scenarios give a
      business analyst that JUnit tests do not.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Time of each layer | Gradle test report (`build/reports/tests/test/index.html`): unit vs repository vs Cucumber |
| Container start cost | first test with PostgreSQL vs the next ones (the singleton base class pays it once) |
| Replay of `assets/payment-requests.csv` | start the app against `docker compose`, post the 798 rows in order, compare with the expected columns: 773 accepted, 25 rejected, fees 83,162 minor units |
| Mutation test (stretch) | PIT mutation score of the fee/limit service |

## Stretch goals

- Turn the SWIFT fee examples into a `@ParameterizedTest` with `@CsvSource`, then compare it with the Scenario Outline.
- Add PIT (`info.solidsoft.pitest` Gradle plugin) and kill the surviving mutants with better assertions.
- Replace `@DynamicPropertySource` with `@ServiceConnection` on the container and compare.
- Add a `@WebMvcTest` slice for the controller with `@MockitoBean` for the service.

## How to verify

The checks start red. Expected first failures:
`PaymentRulesCheck > sepa_credit_transfer_is_free() FAILED ... expected: 201 but was: 404`,
`TestingTechniquesCheck > a_pure_mockito_unit_test_covers_the_fee_and_limit_service() FAILED ... Expecting actual not to be empty`,
and every scenario `FAILED ... CucumberBackendException: Please annotate a glue class with some context configuration`.
