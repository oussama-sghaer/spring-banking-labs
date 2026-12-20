# Chapter 4: Scenarios that the owner can read

> 50 minutes. Continue in your `cafe` packages, with the database of chapter 3.

## 4.1 "That is not what I meant"

The owner says: *"Every tenth coffee is free."* You build it. A week later:

> "Why did Mia pay for her tenth coffee?"
> "It was happy hour. She paid half."
> "But it was her tenth!"
> "The rules say that happy hour comes first."
> "Which rules?"

Your unit tests were all green. They proved that the code does what *you* understood. The owner could not read
them, so nobody noticed the misunderstanding.

**BDD**, behaviour-driven development, attacks exactly this: write the examples **together**, in words that
both sides understand, *before* the code. And then let the computer run the same text as a test. That second
part is what **Cucumber** does.

## 4.2 Gherkin: a small language for examples

Create `src/test/resources/cafe/loyalty.feature`:

```gherkin
Feature: Loyalty card
  Every tenth coffee is free, so that regular customers come back.

  Background:
    Given it is 10:00

  Scenario: the tenth coffee is free
    Given Mia already bought 9 coffees
    When Mia buys a coffee
    Then she pays 0.00 EUR

  Scenario Outline: happy hour is half price
    Given it is <time>
    When Mia buys a coffee
    Then she pays <price> EUR

    Examples:
      | time  | price |
      | 14:59 | 4.00  |
      | 15:00 | 2.00  |
```

| Word | Meaning |
|---|---|
| `Feature` | The topic, with a few free lines that explain why it exists |
| `Background` | Steps that run before every scenario in this file |
| `Scenario` | One example |
| `Given` | The world before |
| `When` | The one thing that happens |
| `Then` | What must be true now |
| `And`, `But` | "The same kind as the line before" |
| `Scenario Outline` + `Examples` | One scenario, once for each row of the table |

You know this shape: given, when, then, from chapter 1. Now the owner can read it, and can say *"wait, what if
the tenth coffee is during happy hour?"* on Monday instead of in three weeks. **That conversation is the real
product. The running test is a bonus.**

## 4.3 Say what, not how

```gherkin
# Bad: a description of a web page
When I click the green button "Order" and wait 2 seconds
Then the div "total" contains "0.00"

# Good: a description of the business
When Mia buys a coffee
Then she pays 0.00 EUR
```

If the button turns blue, the first one is broken although the café works. The second one survives a new
design, and even a change from a website to an app. A good test of your text: could you read it to the owner
on the telephone?

## 4.4 From words to Java: the glue

Cucumber cannot understand English. Somebody has to connect each sentence with a Java method. These methods
are called **step definitions**, or **glue**.

First, the app needs a door. In `src/main/java`:

```java
// CoffeeController.java
@RestController
class CoffeeController {

    private final PriceService prices;
    private final CoffeeRepository coffees;
    private final Clock clock;

    CoffeeController(PriceService prices, CoffeeRepository coffees, Clock clock) {
        this.prices = prices;
        this.coffees = coffees;
        this.clock = clock;
    }

    @PostMapping("/cafe/{customer}/coffees")
    long buy(@PathVariable String customer) {
        long price = prices.priceFor(customer);
        coffees.save(customer, price, clock.instant());
        return price;
    }
}
```

```java
// CafeConfig.java
@Configuration
class CafeConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    PriceService priceService(CoffeeHistory history, Clock clock) {
        return new PriceService(history, clock);
    }
}
```

Now the glue, in `src/test/java`. One class starts Spring:

```java
// CafeSpringConfig.java
@CucumberContextConfiguration
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(CafeSpringConfig.TestTime.class)
public class CafeSpringConfig extends PostgresTestBase {

    @TestConfiguration
    static class TestTime {

        @Bean
        @Primary
        MovableClock movableClock() {
            return new MovableClock();
        }
    }
}
```

```java
// MovableClock.java, in src/test/java
class MovableClock extends Clock {

    private Instant now = Instant.parse("2027-01-11T10:00:00Z");

    void moveTo(String time) {
        now = Instant.parse("2027-01-11T" + time + ":00Z");
    }

    @Override
    public Instant instant() {
        return now;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }
}
```

`@Primary` means: "if there are two clocks, take this one". So the whole app now lives in our time.

And one class holds the steps:

```java
// LoyaltySteps.java
public class LoyaltySteps {

    @Autowired
    private MovableClock clock;

    @Autowired
    private CoffeeRepository coffees;

    @Value("${local.server.port}")
    private int port;

    private final String visit = UUID.randomUUID().toString();
    private long paid;

    @Given("it is {word}")
    public void it_is(String time) {
        clock.moveTo(time);
    }

    @Given("{word} already bought {int} coffees")
    public void already_bought(String name, int count) {
        for (int i = 0; i < count; i++) {
            coffees.save(name + visit, 400, clock.instant());
        }
    }

    @When("{word} buys a coffee")
    public void buys_a_coffee(String name) throws Exception {
        var uri = URI.create("http://localhost:" + port + "/cafe/" + name + visit + "/coffees");
        var request = HttpRequest.newBuilder(uri).POST(HttpRequest.BodyPublishers.noBody()).build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        paid = Long.parseLong(response.body());
    }

    @Then("she pays {bigdecimal} EUR")
    public void she_pays(BigDecimal euros) {
        assertThat(paid).isEqualTo(euros.movePointRight(2).longValueExact());
    }
}
```

The placeholders turn text into Java values:

| Placeholder | Matches | Java type |
|---|---|---|
| `{int}` | `9` | `int` |
| `{word}` | `Mia`, `10:00`: one word, no spaces | `String` |
| `{string}` | `"in quotes"` | `String`, without the quotes |
| `{bigdecimal}` | `4.00` | `BigDecimal`, so never `double` for money |

`Given`, `When` and `Then` in Java are only for the reader. Cucumber looks at the *text*. So the same text in
two methods is an error, even if one is `@Given` and the other is `@When`.

## 4.5 Run it

Cucumber needs to be told where the files and the glue are:

```java
// LoyaltyFeaturesTest.java
@Suite
@IncludeEngines("cucumber")
@SelectPackages("cafe")
@ConfigurationParameter(key = "cucumber.glue", value = "io.github.oussamasghaer.labs.l07.cafe")
class LoyaltyFeaturesTest {}
```

(The bank has one already: `PaymentFeaturesCheck`.)

```bash
./gradlew :L07-testing-toolbox:test --tests 'io.github.oussamasghaer.labs.l07.cafe.LoyaltyFeaturesTest'
```

What happened in those seconds?

```mermaid
sequenceDiagram
    participant J as JUnit suite
    participant C as Cucumber
    participant S as LoyaltySteps
    participant A as The app (random port)
    participant P as PostgreSQL (container)
    J->>C: run the features in "cafe"
    C->>A: start Spring, once for all scenarios
    loop for each scenario
        C->>S: a NEW LoyaltySteps object
        C->>S: it_is("10:00"), already_bought("Mia", 9)
        S->>P: 9 coffees
        S->>A: POST /cafe/Mia…/coffees
        A->>P: count, then insert
        C->>S: she_pays(0.00)
    end
```

**Now invent a step.** Add this scenario and run again:

```gherkin
  Scenario: cake
    When Mia orders 2 cakes and says "thanks"
```

```
The step 'Mia orders 2 cakes and says "thanks"' is undefined.
You can implement this step using the snippet(s) below:

@When("Mia orders {int} cakes and says {string}")
public void mia_orders_cakes_and_says(Integer int1, String string) {
    // Write code here that turns the phrase above into concrete actions
    throw new io.cucumber.java.PendingException();
}
```

Cucumber writes the first draft of your glue. In the exercise, let it: run the features with no steps, and
collect the snippets. Then look for sentences that differ only in a number or a name, and let one method serve
them all.

## 4.6 Keep the scenarios apart

Look at two details in `LoyaltySteps`:

- **`private long paid`** is a normal field. Cucumber creates a new object for each scenario, so nothing is left
  over from the one before. A `static` field would be shared. Do not do it.
- **`visit`** is a random text behind every name. The app really commits its coffees, and nothing is rolled
  back.

<details>
<summary><b>Predict first:</b> what happens without <code>visit</code>, if every scenario uses the customer <code>Mia</code>?</summary>

We tried it, and added a second "tenth coffee" scenario at the end of the file. The three scenarios before it had
left 12 coffees in the table. With 9 more, Mia's next coffee was number 22, not number 10:

```
expected: 0L
 but was: 400L
```

The scenario is correct, the app is correct, and the test is red. Move it to the top of the file, and it is green.
That is a miserable afternoon.

So: **every scenario gets its own customer**. (Or you empty the tables before each one.) The bank's feature files
speak of "a customer account" without a number. Now you know why that is useful.
</details>

## 4.7 When Cucumber, and when not?

Cucumber costs something: an extra layer of text and glue that somebody has to maintain. It pays off when a
person who does not write Java **reads the scenarios**: the owner, a business analyst, an auditor. If only
developers ever open them, a JUnit test with a good name is cheaper.

And do not put every edge into scenarios. The owner needs *one* example for happy hour. The four exact seconds
belong in the unit test.

| Message | Reason |
|---|---|
| `Please annotate a glue class with some context configuration` | No class with `@CucumberContextConfiguration` in the glue package |
| `Glue class … and … are both (meta-)annotated with @CucumberContextConfiguration` | Two of them. Only one is allowed |
| `DuplicateStepDefinitionException` | The same text in two methods |
| `The step '…' is undefined` | No method fits. Compare the text letter by letter |

## Say it in your own words

1. What problem did green unit tests not find in section 4.1?
2. Why is "click the green button" a bad step? (4.3)
3. What is glue? (4.4)
4. Why does every scenario use its own customer? (4.6)
5. When would you *not* use Cucumber? (4.7)

You can now do **step 6** of [EXERCISE.md](../EXERCISE.md). Delete your `cafe` packages, the `cafe` folder in
`src/test/resources` and `V1__coffee.sql` first.

Next: [Chapter 5, a suite that people trust](05-a-suite-people-trust.md)
