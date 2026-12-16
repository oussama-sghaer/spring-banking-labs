# L07 — Testing toolbox (Mockito, Testcontainers, Cucumber): course

> Read this before EXERCISE.md. Time: about 4 hours of reading and trying the examples.
> Tools: JUnit 6 (Jupiter API), Mockito, Testcontainers 2.0, Cucumber 8.1, Spring Boot 4.2, PostgreSQL 18.

## 1. Why it exists

A bank cannot ship a fee or limit rule "that looked right". A wrong fee is charged to thousands of
customers before anyone notices; a missing limit is a fraud loss; and auditors ask how a rule was
verified. Banks therefore test at several levels, and job postings name the tools: JUnit, Mockito,
Testcontainers, Cucumber/BDD, TDD.

- **Unit tests with Mockito** check the business rule alone, in milliseconds, with the database
  replaced by a mock. You run them hundreds of times a day.
- **Integration tests with Testcontainers** check what a mock cannot: your SQL, your migration, your
  transaction boundaries, against the **same database engine as production**, started in Docker.
  H2 "in PostgreSQL mode" lies about types, functions and locking.
- **BDD with Cucumber** writes the rules as scenarios a business analyst or a compliance officer can
  read and sign ("Given... When... Then..."). The same text is executed against the running app, so
  the specification cannot drift away from the code.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Test pyramid | Many fast unit tests, fewer integration tests, few end-to-end tests |
| SUT | System under test: the class or service you are checking |
| Test double | Anything that replaces a real dependency: dummy, stub, fake, mock, spy |
| Stub | Returns canned answers (`when(...).thenReturn(...)`) |
| Mock | A double you also **verify** interactions on (`verify(...)`) |
| Spy | A real object with some methods stubbed. Use rarely |
| `@Mock` / `@InjectMocks` | Mockito annotations, activated by `@ExtendWith(MockitoExtension.class)` |
| `@MockitoBean` | Spring Boot: replace a bean in the application context by a Mockito mock (was `@MockBean`) |
| Strict stubs | Mockito fails a test that stubs something it never uses (`UnnecessaryStubbingException`) |
| Testcontainers | Library that starts throwaway Docker containers from a test |
| Singleton container | One container started in a static block, shared by every test class in the JVM |
| Ryuk | Testcontainers' sidecar that removes containers when the JVM exits |
| `@DynamicPropertySource` | Injects the container's random port/URL into Spring properties |
| `@ServiceConnection` | Spring Boot alternative: derives connection details from the container itself |
| Test slice | `@JdbcTest`, `@DataJpaTest`, `@WebMvcTest`: starts only one layer of the app |
| Gherkin | The Given/When/Then language of `.feature` files |
| Step definition (glue) | Java method bound to a Gherkin step by a Cucumber expression |
| Cucumber expression | `they send {bigdecimal} EUR by {word}`: typed placeholders, simpler than regex |
| Scenario Outline / Examples | One scenario run once per row of a table |
| `Rule:` | Gherkin keyword that groups the scenarios illustrating one business rule |

## 3. How it works

```mermaid
flowchart TB
    subgraph Unit["Unit test (ms) - Mockito"]
        T1[FeeAndLimitServiceTest] --> S1[FeeAndLimitService]
        S1 -.-> M1[(mock PaymentRepository)]
    end
    subgraph Slice["Repository test (s) - Testcontainers"]
        T2[PaymentRepositoryTest @JdbcTest] --> R2[PaymentRepository] --> P2[(PostgreSQL 18 in Docker)]
    end
    subgraph BDD["Scenario (s) - Cucumber + Spring"]
        F[payment_limits.feature] --> G[PaymentSteps glue] -->|HTTP| A[whole Spring Boot app] --> P3[(same PostgreSQL)]
    end
```

The JUnit Platform runs everything: Jupiter runs your JUnit tests, the **Suite** engine runs
`PaymentFeaturesCheck`, which hands `features/payments` to the **Cucumber engine**. Cucumber-Spring
starts the Spring context once from the single `@CucumberContextConfiguration` class and creates a
fresh instance of each step-definition class per scenario (scenario state stays in fields).

## 4. Annotated examples

### 4.1 A Mockito unit test

```java
@ExtendWith(MockitoExtension.class)            // creates the @Mock fields, strict stubs on
class FeeAndLimitServiceTest {

    @Mock PaymentRepository repository;         // no database, no Spring
    Clock clock = Clock.fixed(Instant.parse("2027-01-11T10:00:00Z"), ZoneOffset.UTC);  // time is an input

    @Test
    void should_reject_payment_crossing_the_daily_limit() {
        when(repository.sumAcceptedOn("ACC-1", LocalDate.of(2027, 1, 11))).thenReturn(4_500_000L);   // stub
        var service = new FeeAndLimitService(repository, clock);

        Decision d = service.decide(new PaymentRequest("ACC-1", "ACC-2", 500_001L, "EUR", Scheme.SEPA));

        assertThat(d.reason()).isEqualTo("DAILY_LIMIT");
    }

    @Test
    void should_not_read_the_database_when_the_instant_cap_already_rejects() {
        new FeeAndLimitService(repository, clock).decide(new PaymentRequest("ACC-1", "ACC-2", 1_500_001L, "EUR", Scheme.INSTANT));
        verifyNoInteractions(repository);        // mock: we verify an interaction (here: none)
    }
}
```

Inject a `Clock`, never call `LocalDate.now()` inside the rule: a test at 23:59 must not fail at 00:01.

### 4.2 The Testcontainers base class (provided in `checks/`)

```java
public abstract class PostgresTestBase {
    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine");
    static { POSTGRES.start(); }                // once per JVM; Ryuk cleans up

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);   // random host port
        ...
    }
}
```

Why not `@Testcontainers` + `@Container` on every class? That restarts PostgreSQL per class and
breaks Spring's cached context (the cached context still points at the stopped container).

### 4.3 A repository test on a real database

```java
@JdbcTest                                                     // DataSource, JdbcClient, Flyway, rollback after each test
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)   // keep OUR PostgreSQL
@Import(PaymentRepository.class)
class PaymentRepositoryTest extends PostgresTestBase {
    @Autowired PaymentRepository repository;

    @Test
    void should_sum_only_accepted_payments_of_the_day() { ... 23:59:59 counts, 00:00:00 next day does not ... }
}
```

### 4.4 Gherkin and glue

```gherkin
Rule: a debtor account sends at most 50,000.00 EUR per day, counting only accepted payments
  Scenario: the payment that crosses the daily limit is rejected
    Given a customer account that already sent 45000.00 EUR today
    When they send 5000.01 EUR by SEPA
    Then the payment is rejected with reason "DAILY_LIMIT"
```

```java
@CucumberContextConfiguration
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class CucumberSpringConfig extends PostgresTestBase { }      // exactly one per glue path

public class PaymentSteps {                                          // new instance per scenario
    @Value("${local.server.port}") int port;
    private HttpResponse<String> last;

    @When("they send {bigdecimal} EUR by {word}")
    public void they_send(BigDecimal eur, String scheme) throws Exception {
        last = post(eur.movePointRight(2).longValueExact(), scheme);  // amounts as minor units, never double
    }
}
```

## 5. Common mistakes

- **Mocking what you own and then testing the mock.** If the test only checks that `when` returned what you told it, it tests nothing.
- **Mocking the database to test SQL.** A mock cannot tell you the `where` clause is wrong. That is the repository test's job.
- **H2 instead of the real engine.** Different types, functions and locking; green tests, red production.
- **`@SpringBootTest` everywhere.** Slow suites people stop running. Use the lowest level that can catch the bug.
- **One container per test class** with `@Container`: slow, and breaks Spring's context cache.
- **Scenarios that describe clicks** ("When I click the blue button") instead of business behaviour.
- **Two `@CucumberContextConfiguration` classes** in the glue path: Cucumber refuses to start.
- **Shared state between scenarios** (static fields, same account in every scenario): order-dependent tests.
- **`double` for money** in step definitions: use `BigDecimal` and minor units.

## 6. Interview questions

1. **Mock vs stub?** A stub gives answers; a mock is also verified for interactions. Mockito objects can play both roles.
2. **When would you not use a mock?** For value objects, for the code under test itself, and for the database when the SQL is what you are testing.
3. **What is strict stubbing?** Mockito fails the test if a stub is unused, which catches stale or wrong test setup.
4. **Why Testcontainers rather than H2?** Same engine, same version, same SQL dialect and behaviour as production.
5. **How do you keep Testcontainers suites fast?** Singleton containers, reuse the Spring context, slices instead of full contexts, parallel forks.
6. **`@DynamicPropertySource` vs `@ServiceConnection`?** Both wire the container into Spring; `@ServiceConnection` derives the properties from the container type automatically.
7. **What does BDD add over unit tests?** A shared, executable specification in business language that analysts and testers can read and review.
8. **Scenario vs Scenario Outline?** An outline runs the same steps for each row of an Examples table.
9. **How does Cucumber get Spring beans into step definitions?** cucumber-spring starts the context from the `@CucumberContextConfiguration` class and autowires glue classes, one instance per scenario.
10. **What is TDD's cycle?** Red (a failing test), green (the simplest code that passes), refactor (clean up with the test as safety net).

## 7. Further reading (in this order)

1. Spring Boot reference, "Testing": https://docs.spring.io/spring-boot/reference/testing/index.html
2. Mockito javadoc (the main documentation): https://javadoc.io/doc/org.mockito/mockito-core/latest/org/mockito/Mockito.html
3. Testcontainers for Java: https://java.testcontainers.org/
4. Cucumber, Gherkin reference: https://cucumber.io/docs/gherkin/reference/
5. Cucumber JUnit Platform engine: https://github.com/cucumber/cucumber-jvm/tree/main/cucumber-junit-platform-engine
6. Martin Fowler, "Mocks Aren't Stubs": https://martinfowler.com/articles/mocksArentStubs.html
7. Ham Vocke, "The Practical Test Pyramid": https://martinfowler.com/articles/practical-test-pyramid.html
