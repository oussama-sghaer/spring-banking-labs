# Chapter 5: A suite that people trust

> 25 minutes. Mostly reading, with two small experiments.

Writing tests is the easy half. Keeping a suite so fast and so honest that people *believe* it is the other
half. A suite dies in two ways: it becomes slow, so nobody runs it, or it lies, so nobody listens.

## 5.1 Why is it slow? Count the starts

The expensive thing is rarely the test. It is starting Spring and the database. Spring knows that, and keeps a
started application (the **context**) to use it again for the next test class, if the configuration is *exactly
the same*.

We ran four small test classes against one PostgreSQL container. Three have the same annotations. The fourth
replaces one bean with a Mockito mock (`@MockitoBean`):

| Class | Spring starts? |
|---|---|
| `SharedATest` | Yes, 5.6 s |
| `SharedBTest` | No, reused |
| `SharedCTest` | No, reused |
| `ZMockTest`, with `@MockitoBean` | **Yes, again**: 3.0 s |

<details>
<summary><b>Predict first:</b> 40 test classes, and each one mocks a different bean. How many starts?</summary>

Up to 40. Every different combination is a different application for Spring. Somebody adds
`@MockitoBean` "only here", then somebody else does, and one day the build is slow and nobody knows why.

So: a few common configurations, usually in a base class, and many tests that share them. If you need many
mocks, you probably want a unit test without Spring.
</details>

To see it yourself, count the lines with `Started … in … seconds` in the test output.

**The same thinking for containers.** Many tutorials put `@Testcontainers` and `@Container` on each class. Then
the database starts and stops **once per class**. And it can fail in a confusing way: Spring keeps the old
application for the next class, and that application still has the address of the first database, which is
gone. That is why `PostgresTestBase` starts one container in a `static` block and never stops it.

## 5.2 Why does it lie? Flaky tests

A **flaky** test is sometimes green and sometimes red, with the same code. It is worse than no test, because it
teaches the team to press "run again".

| Cause | Cure | Where |
|---|---|---|
| The real time, `now()` | A `Clock` as an input | Chapter 2 |
| Data left by another test | Rollback, or its own customer | Chapters 3 and 4 |
| The order of a list without `order by` | Sort it, or use `containsExactlyInAnyOrder` | Always |
| `Thread.sleep` and hope | Wait for a condition, with Awaitility | [L03, chapter 6](../../L03-kafka/course/06-more-hands-and-tests.md) |
| A fixed port, which is in use | `RANDOM_PORT`, Testcontainers | Chapter 4 |
| The language or time zone of the computer | Say it explicitly in the test | L02, chapter 2 |

The last one is real: in L02 the validation messages came out in French on one computer and in English on
another.

**Rule for the team:** a flaky test is a bug with high priority. Repair it today, or remove it today and write
down why. Do not just run it again.

## 5.3 Does a green suite mean anything?

**Coverage** tells you which lines were *executed* by tests. L01 used it as a quality gate. But look at this
test:

```java
@Test
void price() {
    new PriceService(history, clock).priceFor("mia");
}
```

Every line it touches counts as covered. And it checks **nothing**: there is no assertion. So read coverage like
this:

- Low coverage: certain news. These lines are not tested.
- High coverage: uncertain news. The lines ran. Maybe somebody looked at the result.

A better question is: **if I break the code, does a test turn red?** Try it by hand. In `PriceService` change
`hour < HAPPY_HOUR_END` to `hour <= HAPPY_HOUR_END` and run the tests.

<details>
<summary><b>Predict first:</b> which test finds it?</summary>

Only one row of one test: `17:00:00, 400`. Without that edge from chapter 1, the customers would have a happy
hour of three hours, and the suite would be green, with 100% coverage.
</details>

A tool can do this for you, hundreds of times. It changes a `<` to `<=`, a `+` to a `-`, removes a call, and
runs your tests each time. This is called **mutation testing**. A changed version that no test notices is a
*surviving mutant*, and shows you a missing test. For Java the tool is **PIT**. It is a stretch goal in the
exercise.

## 5.4 A checklist for your next pull request

1. Is each rule tested at the lowest level that can catch the mistake?
2. Are the edges there, and not only the comfortable middle?
3. Have I seen each new test red?
4. Can the tests run in any order, and twice in a row?
5. Do the names tell the story without the code?
6. Can I delete a test that says nothing new? Deleting is allowed.

## Say it in your own words

1. When can Spring reuse a started application, and what prevents it? (5.1)
2. Why is a flaky test worse than no test? (5.2)
3. Why does 100% coverage not mean that the code is tested? (5.3)
4. What is a surviving mutant? (5.3)

Now finish **step 7** and the measurements of [EXERCISE.md](../EXERCISE.md). Compare the time of your three
layers with the pyramid of chapter 1.
