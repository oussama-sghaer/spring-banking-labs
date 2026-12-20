# L07 — Testing toolbox (Mockito, Testcontainers, Cucumber): course

> Start here. About 3 h 30 in total, with a lot of typing. You need
> [L01, chapters 1 to 3](../L01-ci-quality/COURSE.md) (Spring basics and your first tests). Docker Desktop must be
> running from chapter 3.

## The story

A bank changes the rule for a fee. The change is one line. If it is wrong, thousands of customers pay the wrong
fee before anybody notices, and an auditor asks: "How did you check this?" The answer "I tried it once" is
expensive.

So banks test on three levels. The rule alone, in milliseconds. The SQL, against a real database. And the
whole application, with examples that a person from the business can read and sign. This lab gives you one tool
for each level, and the judgement to choose.

You learn all of it first in a café with a loyalty card. Then you build the bank's version alone.

## The chapters

| # | Chapter | After it you can | Time |
|---|---|---|---|
| 1 | [Which test for which question?](course/01-which-test.md) | Choose the cheapest test that finds the mistake | 25 min |
| 2 | [Red, green, refactor, with Mockito](course/02-tdd-and-mockito.md) | Work test-first, and replace a dependency | 55 min |
| | *Do steps 1 and 2 of [EXERCISE.md](EXERCISE.md)* | | |
| 3 | [A real database, please](course/03-a-real-database.md) | Test your SQL with Testcontainers and `@JdbcTest` | 45 min |
| | *Do steps 3 to 5* | | |
| 4 | [Scenarios that the owner can read](course/04-scenarios-with-cucumber.md) | Write Gherkin and connect it to a running app | 50 min |
| | *Do step 6* | | |
| 5 | [A suite that people trust](course/05-a-suite-people-trust.md) | Keep a suite fast and honest | 25 min |
| | *Do step 7 and the measurements* | | |

You can also finish all the chapters first, and then do the whole exercise.

## How to use it

- **Type the café code**, do not copy it. Your fingers remember things your eyes skip.
- **See every test red once.** If you skip that, you have only practised typing.
- **Predict first.** Answer every question before you open the hidden part.
- **Delete everything that belongs to the café before the exercise**: both `cafe` packages,
  `src/test/resources/cafe` and `V1__coffee.sql`. The checks look for your tests in every package, so the café
  could turn a check green that you have not earned.
- The café never shows the bank's solution. Where the bank is different, the chapter tells you *what* is
  different and leaves the *how* to you.

## When you are stuck in the exercise

| Symptom | Go to |
|---|---|
| `UnnecessaryStubbingException` or `PotentialStubbingProblem` | Chapter 2, section 2.6 |
| A test is green in the morning and red in the evening | Chapter 2, section 2.5 |
| `Result value is null but no null value expected` | Chapter 3, section 3.5 |
| `Found more than one migration with version 1` | Chapter 3, section 3.7 |
| `PaymentFeaturesCheck > initializationError` when you run one test | Chapter 2, the setup at the top |
| Payments of 23:59:59 are in the wrong day | Chapter 3, section 3.6 |
| `Please annotate a glue class with some context configuration` | Chapter 4, section 4.7 |
| A scenario is green alone and red together with the others | Chapter 4, section 4.6 |
| Spring starts again and again | Chapter 5, section 5.1 |

## Interview questions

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

## Further reading (in this order)

1. Spring Boot reference, "Testing": https://docs.spring.io/spring-boot/reference/testing/index.html
2. Mockito javadoc (the main documentation): https://javadoc.io/doc/org.mockito/mockito-core/latest/org/mockito/Mockito.html
3. Testcontainers for Java: https://java.testcontainers.org/
4. Cucumber, Gherkin reference: https://cucumber.io/docs/gherkin/reference/
5. Cucumber JUnit Platform engine: https://github.com/cucumber/cucumber-jvm/tree/main/cucumber-junit-platform-engine
6. Martin Fowler, "Mocks Aren't Stubs": https://martinfowler.com/articles/mocksArentStubs.html
7. Ham Vocke, "The Practical Test Pyramid": https://martinfowler.com/articles/practical-test-pyramid.html
