# Chapter 1: Which test for which question?

> 25 minutes, only reading and thinking. You know `@Test` and `assertThat` from
> [L01, chapter 3](../../L01-ci-quality/course/03-tests-that-tell-you-why.md).

## 1.1 The café's free coffee disaster

The café has a new rule: **every tenth coffee is free**. A developer writes it on Friday afternoon, orders one
coffee, pays €4.00, and goes home happy. "I tested it."

On Monday, *every* customer drinks for free on their first visit. The rule said `count % 10 == 0`, and a new
customer has bought 0 coffees. Zero is divisible by ten.

```java
return coffeesSoFar % 10 == 0 ? 0 : 400;      // Friday, 17:55
```

The developer tested *something*. But not the interesting cases: the first coffee, the ninth, the tenth, the
eleventh. A good test is a good **question**, and this lab teaches you to ask questions at the right price.

## 1.2 Three questions, three kinds of test

The free coffee needs three things to work, and they can break separately:

| Question | What can be wrong | Cheapest test that can see it |
|---|---|---|
| Is the **rule** right? | `%`, `<` or `<=`, the order of two rules | **Unit test**: plain Java, milliseconds |
| Does the **SQL** count correctly? | A wrong `where`, a missing column | **Integration test** with a real database, seconds |
| Does the **whole café** do what the owner asked for? | Wiring, HTTP, JSON, a misunderstanding | **Scenario** on the running app, seconds |

```mermaid
flowchart TB
    subgraph S["Few: scenarios (chapter 4)"]
      A["'When Mia buys a coffee, then she pays 0.00'<br/>HTTP + Spring + database"]
    end
    subgraph I["Some: integration tests (chapter 3)"]
      B["CoffeeRepository + real PostgreSQL"]
    end
    subgraph U["Many: unit tests (chapter 2)"]
      C["PriceService alone, with a stand-in for the database"]
    end
    S --> I --> U
```

This shape is called the **test pyramid**: many small tests, few big ones.

<details>
<summary><b>Predict first:</b> the big test checks everything at once. Why not write only big tests?</summary>

Three reasons:

1. **Slow.** You run 200 unit tests in the time you need to pick up your cup. A slow suite is a suite that
   nobody runs.
2. **Vague.** A red unit test says "the tenth coffee costs 400 instead of 0". A red big test says "expected
   200 but was 500", and you start searching.
3. **Too many combinations.** Five rules with four interesting cases each: the unit tests need about 20 cases.
   From the outside you would need to prepare a whole database for each one.

But only small tests are not enough either. Every wheel can be perfect, and the car still has no engine.
</details>

## 1.3 The rule for choosing

> **Use the smallest test that can fail for the reason you are worried about.**

Read it again, because it answers most discussions in code reviews. Practise:

| I am worried that … | Test |
|---|---|
| … 16:59 still counts as happy hour | Unit |
| … my `sum()` returns `null` for a new customer | Real database. No stand-in would tell you |
| … the field is called `price` in the JSON, and not `priceCents` | Web test (`@WebMvcTest`, L02) |
| … the migration fails on PostgreSQL | Real database |
| … the owner and I understand "every tenth" differently | Scenario, written together |

## 1.4 What makes a test good?

A test has three parts. Many people mark them with empty lines:

```java
@Test
void should_give_the_tenth_coffee_for_free() {
    when(history.countFor("mia")).thenReturn(9);          // given: the world before

    long price = service.priceFor("mia");                 // when: one action

    assertThat(price).isZero();                           // then: what must be true
}
```

(The first line is new. Chapter 2 explains it.) Four habits make the difference:

- **The name is a sentence about the behaviour.** In two years it is the only documentation that cannot be
  out of date.
- **One reason to fail.** If it is red, you know what broke.
- **It tests *what*, not *how*.** If you rename a private method and 30 tests turn red, the tests are glued to
  the inside.
- **You have seen it red.** A test that cannot fail is decoration.

## 1.5 Edges: where the bugs live

Nobody writes a bug for the fifth coffee. Bugs sit at the **edges**, where one rule ends and another starts.
For each rule, write down the edge, one step before it and one step after it.

| Rule | Cases worth testing |
|---|---|
| Every tenth coffee is free | 9th, **10th**, 11th, and the very first |
| Happy hour from 15:00 to 17:00 | 14:59:59, **15:00:00**, 16:59:59, **17:00:00** |

Is 17:00:00 exactly still happy hour? The owner did not say. **Writing the test found a question that the
specification forgot.** That is worth more than the test itself.

**Your turn.** Open [EXERCISE.md](../EXERCISE.md), look at the *Rules* table, and write down the edges of every
rule on paper. You will need this list in step 2. Is there a rule where the specification already answers the
"exactly at the limit" question?

## Say it in your own words

1. Why did the Friday test not find the bug? (1.1)
2. Give two reasons against testing everything through HTTP. (1.2)
3. What is the rule for choosing a kind of test? (1.3)
4. What are the interesting cases for "happy hour until 17:00"? (1.5)

Next: [Chapter 2, red, green, refactor, with Mockito](02-tdd-and-mockito.md)
