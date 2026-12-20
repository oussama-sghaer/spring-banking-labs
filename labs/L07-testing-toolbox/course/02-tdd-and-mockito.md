# Chapter 2: Red, green, refactor, with Mockito

> 55 minutes, with a lot of typing. Do not skip the red steps. They are the point.

**Set up the playground.** Create the package `io.github.oussamasghaer.labs.l07.cafe` **twice**: in
`src/main/java` and in `src/test/java`. Run only your café tests with:

```bash
./gradlew :L07-testing-toolbox:test --tests 'io.github.oussamasghaer.labs.l07.cafe.*'
```

Write the full package name. With a short pattern such as `'*cafe*'`, Gradle also starts the bank's Cucumber suite,
finds nothing in it, and ends with `PaymentFeaturesCheck > initializationError FAILED`.

**Delete both packages before the exercise.** The checks look for your tests in every package, so café tests
could turn a check green that you have not earned.

## 2.1 The rhythm

**TDD**, test-driven development, is a small loop:

```mermaid
flowchart LR
    R["RED<br/>write a test that fails"] --> G["GREEN<br/>the simplest code that passes"]
    G --> F["REFACTOR<br/>clean up, stay green"]
    F --> R
```

It feels backwards, like writing the receipt before the meal. But it has a nice effect: you have to decide
*what the code should do* before you get lost in *how*. And every test has been red once, so you know that it
works.

The café's rules today:

1. A coffee costs €4.00. (We count in cents: `400`. Never use `double` for money.)
2. Every tenth coffee of a customer is free.
3. From 15:00 to 17:00 it is happy hour: half price. Happy-hour coffees are always €2.00, even the tenth.

## 2.2 A service that needs something we do not have

To know whether this is the tenth coffee, the price service must ask: "how many did Mia buy already?" Later, a
database will answer. Today there is none, and we do not need one. We write down only the **question**:

```java
// CoffeeHistory.java
interface CoffeeHistory {

    int countFor(String customer);
}
```

And an empty service, just enough to compile:

```java
class PriceService {

    private final CoffeeHistory history;

    PriceService(CoffeeHistory history) {
        this.history = history;
    }

    long priceFor(String customer) {
        throw new UnsupportedOperationException("not yet");
    }
}
```

There is no `@Service`, and no Spring at all in this chapter. A unit test creates the object with `new`, like
any other Java object. That is the quiet reward for constructor injection.

## 2.3 The actor: your first stub

In the test, who plays the role of `CoffeeHistory`? **Mockito** hires an actor for you:

```java
@ExtendWith(MockitoExtension.class)
class PriceServiceTest {

    @Mock
    private CoffeeHistory history;

    @Test
    void should_charge_the_normal_price() {
        when(history.countFor("mia")).thenReturn(3);

        assertThat(new PriceService(history).priceFor("mia")).isEqualTo(400);
    }
}
```

| Piece | Meaning |
|---|---|
| `@ExtendWith(MockitoExtension.class)` | Mockito works together with JUnit in this class |
| `@Mock` | "Give me an actor that looks like a `CoffeeHistory`" |
| `when(…).thenReturn(3)` | The script: "if somebody asks you for mia, say 3" |

An actor **without** a script is polite and empty: it returns `0`, `false`, `null` or an empty list. It never
fails. Keep that in mind for section 2.6.

Run it: **red**, `UnsupportedOperationException: not yet`. Now the simplest code that passes: `return 400;`.
Green. Yes, that is almost cheating. The *next test* will force you to write something better.

## 2.4 The second rule: the tenth coffee

```java
@Test
void should_give_the_tenth_coffee_for_free() {
    when(history.countFor("mia")).thenReturn(9);

    assertThat(new PriceService(history).priceFor("mia")).isZero();
}
```

Red: `expected: 0L but was: 400L`. This is a good red: it fails for the right reason. Write the code yourself, and then add a test for the first coffee, so that the Friday disaster of
chapter 1 cannot come back.

<details>
<summary><b>One possible solution</b></summary>

```java
long priceFor(String customer) {
    int thisCoffee = history.countFor(customer) + 1;
    return thisCoffee % 10 == 0 ? 0 : 400;
}
```
</details>

## 2.5 The third rule: time is an input

Happy hour needs to know what time it is. The obvious code is `LocalTime.now()`.

<details>
<summary><b>Predict first:</b> what is wrong with <code>LocalTime.now()</code> when you want to test it?</summary>

The test gives a different answer in the afternoon. It is green all morning, and red after lunch. Nobody
understands why, somebody writes "flaky test, just run it again", and from that day nobody trusts the suite.

The time is an **input** of the rule, exactly like the customer. An input has to come in from outside.
</details>

Java has a class for it: `java.time.Clock`. The real app gets a real clock. The test gets one that is stuck:

```java
Clock.fixed(Instant.parse("2027-01-11T15:30:00Z"), ZoneOffset.UTC)      // always 15:30
```

Write the test first, then change the service. Here are both, so you can compare when you are done:

```java
// PriceService.java
class PriceService {

    private static final long FULL_PRICE = 400;
    private static final int HAPPY_HOUR_START = 15;
    private static final int HAPPY_HOUR_END = 17;

    private final CoffeeHistory history;
    private final Clock clock;

    PriceService(CoffeeHistory history, Clock clock) {
        this.history = history;
        this.clock = clock;
    }

    long priceFor(String customer) {
        if (isHappyHour()) {
            return FULL_PRICE / 2;
        }
        int thisCoffee = history.countFor(customer) + 1;
        return thisCoffee % 10 == 0 ? 0 : FULL_PRICE;
    }

    private boolean isHappyHour() {
        int hour = LocalTime.now(clock).getHour();
        return hour >= HAPPY_HOUR_START && hour < HAPPY_HOUR_END;
    }
}
```

```java
// PriceServiceTest.java
@ExtendWith(MockitoExtension.class)
class PriceServiceTest {

    @Mock
    private CoffeeHistory history;

    @Test
    void should_charge_the_normal_price() {
        when(history.countFor("mia")).thenReturn(3);

        assertThat(serviceAt("10:00:00").priceFor("mia")).isEqualTo(400);
    }

    @Test
    void should_give_the_tenth_coffee_for_free() {
        when(history.countFor("mia")).thenReturn(9);

        assertThat(serviceAt("10:00:00").priceFor("mia")).isZero();
    }

    @Test
    void should_not_ask_for_the_history_during_happy_hour() {
        assertThat(serviceAt("15:30:00").priceFor("mia")).isEqualTo(200);

        verifyNoInteractions(history);
    }

    @ParameterizedTest(name = "at {0} a coffee costs {1} cents")
    @CsvSource({
            "14:59:59, 400",
            "15:00:00, 200",
            "16:59:59, 200",
            "17:00:00, 400"
    })
    void should_respect_the_edges_of_happy_hour(String time, long price) {
        assertThat(serviceAt(time).priceFor("mia")).isEqualTo(price);
    }

    private PriceService serviceAt(String time) {
        return new PriceService(history, Clock.fixed(Instant.parse("2027-01-11T" + time + "Z"), ZoneOffset.UTC));
    }
}
```

Two new tools:

- **`verifyNoInteractions(history)`** checks the actor *after* the show: "did anybody talk to you?" Happy hour
  does not depend on the history, so we must not ask. With a real database that is one query less for each
  coffee, and it proves the **order** of the two rules.
- **`@ParameterizedTest`** runs one test once for each line of the table. Four edges, one method, and the
  report shows four names.

## 2.6 When Mockito complains, it is helping you

Break your tests in these ways, and read the messages. You will meet them all again.

**A script that nobody used.** In the happy-hour test, add `when(history.countFor("mia")).thenReturn(9);` as
the first line:

```
org.mockito.exceptions.misusing.UnnecessaryStubbingException:
Unnecessary stubbings detected.
Clean & maintainable test code requires zero unnecessary code.
```

You told the actor a line for a scene that never happens. Either the line is left over, or the code does not
do what you think.

**The wrong question.** Write the script for `"tom"` and ask the price for `"mia"`:

```
org.mockito.exceptions.misusing.PotentialStubbingProblem:
Strict stubbing argument mismatch. Please check:
 - this invocation of 'countFor' method:
    history.countFor("mia");
 - has following stubbing(s) with different arguments:
    1. history.countFor("tom"); stubbed with: [Returns: 9]
```

Without this check the actor would politely answer `0`, and you would search for a long time. These two checks
are called **strict stubs**, and `MockitoExtension` turns them on.

**A call that did not happen.** `verify(history).countFor("mia");` in the happy-hour test gives:

```
Wanted but not invoked:
history.countFor("mia");
Actually, there were zero interactions with this mock.
```

## 2.7 Stub or mock?

Interviewers love this question, and the answer is short:

- A **stub** gives answers: `when(…).thenReturn(…)`. The test then checks the *result*.
- A **mock** is checked afterwards: `verify(…)`. The test checks that a *call* happened, or did not.

In Mockito the same object can play both roles. **Prefer checking results.** Use `verify` only when the call
*is* the result, such as "an e-mail was sent" or "the database was not asked".

| Replace it with a mock? | |
|---|---|
| A database, a payment provider, a mail server, behind an interface of yours | Yes, in a unit test |
| A simple value, such as a record or a `BigDecimal` | No. Create a real one |
| The class you are testing | Never. Then you test Mockito |
| A library class with complicated behaviour, such as `JdbcClient` | No. You would only write down your own beliefs about it |

The last line matters most. If you mock the database to test your SQL, the actor says what *you* wrote in the
script. The SQL can be complete nonsense, and the test is green. That is chapter 3.

## 2.8 Challenge, without a solution

The owner has a new idea: the third customer of the day gets a cookie. Do it with TDD: write the list of edges,
then one red test, then the code. Which new question must your service ask, and to whom?

## Say it in your own words

1. Why do you want to see a test red before it is green? (2.1)
2. What does an actor without a script answer, and why is that dangerous? (2.3)
3. Why should a service receive a `Clock`? (2.5)
4. What is the difference between a stub and a mock? (2.7)
5. Why does mocking the database not test your SQL? (2.7)

Next: [Chapter 3, a real database, please](03-a-real-database.md). Or first do **steps 1 and 2** of
[EXERCISE.md](../EXERCISE.md), without the `cafe` packages.
