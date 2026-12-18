# Chapter 3: Tests that tell you why

> 20 minutes. A pipeline runs your tests on every change, so the pipeline is only as good as the tests.

You checked the app by hand with `curl`. It took two minutes. Now do it again after every change, for every
endpoint, for three years, and never forget one. That is why we write tests: a test is a `curl` that never
gets bored.

## 3.1 Anatomy of a test

Open `AccountRepositoryTest.java`:

```java
class AccountRepositoryTest {

    private final AccountRepository repository = new AccountRepository();   // arrange

    @Test
    void should_find_account_by_iban_ignoring_spaces_and_case() {
        assertThat(repository.findByIban("lu25 9992 7109 4777 5204")).get() // act
                .extracting(Account::accountId).isEqualTo("ACC-000001");    // assert
    }
}
```

- **Arrange, act, assert**: prepare, do one thing, check the result. Nearly every good test has this shape.
- **There is no Spring here.** Just `new`. It runs in milliseconds. Constructor injection makes this
  possible, which is one more reason to like it.
- **The name is a sentence.** When it fails in CI you read "should find account by iban ignoring spaces and
  case FAILED", and you know what broke before opening any file. `test1 FAILED` tells you nothing.

## 3.2 Testing the controller without a real server

Calling `controller.byId("ACC-000001")` directly would skip the interesting parts: the path, the status
code, the JSON. So Spring offers a "slice": only the web layer.

```java
@WebMvcTest(AccountController.class)     // start only the web layer, with this controller
@Import(AccountRepository.class)         // the slice ignores @Repository classes, so add it by hand
class AccountControllerTest {

    @Autowired
    private MockMvc mvc;                 // sends pretend HTTP requests, no network

    @Test
    void should_return_account_as_json() throws Exception {
        mvc.perform(get("/accounts/ACC-000001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.iban").value("LU259992710947775204"));
    }
}
```

`jsonPath` reads inside the JSON. `$` is the whole document, `$.iban` is its `iban` field, and
`$[0].iban` is the `iban` of the first item in a list.

## 3.3 Which kind of test?

| Kind | Starts | Speed | Good at finding |
|---|---|---|---|
| Unit | Nothing, plain `new` | Milliseconds | Mistakes in logic |
| Slice (`@WebMvcTest`) | The web layer | About a second | Wrong path, status or JSON |
| Full (`@SpringBootTest`) | The whole application | Seconds | Parts that do not fit together |

Write many of the first and few of the last. A full test that fails says "something is wrong somewhere". A
unit test that fails says "this line".

## 3.4 A test that cannot fail is worse than no test

```java
@Test
void should_find_account() {
    var result = repository.findById("ACC-000001");
    assertThat(result).isNotNull();
}
```

**Is this test useful?** Think before you open the answer.

<details><summary>Answer</summary>

No. `findById` returns an `Optional`, and an **empty** `Optional` is not `null` either. The test is green
even when no account is found. It gives you confidence you have not earned.

**The cure takes ten seconds: break the code and watch the test fail.** If it stays green, it was never
testing anything.
</details>

Try it on the real code. In `AccountRepository.findByIban`, delete `.toUpperCase()`. Then run:

```bash
./gradlew :L01-ci-quality:test --tests 'AccountRepositoryTest'
```

Exactly one test should fail, and its name should tell you what you broke. Put the code back.

## 3.5 What are the "checks"?

This lab has two folders of tests:

| Folder | Who wrote it | State when you start |
|---|---|---|
| `src/test/java` | Ordinary tests of the service | 6 green |
| `checks/` | Tests of **your exercise** | 11 red |

The checks open the files you are going to write (the workflow, the Jenkinsfile, the Gradle build) and
verify what is inside. Red is your to-do list. The failure message usually says what is missing:
`missing .github/workflows/l01-ci.yml (see EXERCISE.md)`.

When it is red, open the report instead of scrolling in the terminal:
`labs/L01-ci-quality/build/reports/tests/test/index.html`.

## Say it in your own words

1. Why does `AccountRepositoryTest` not need Spring? (3.1)
2. What does `@WebMvcTest` start, and what does it leave out? (3.2)
3. How do you find out if a green test is really testing something? (3.4)

Next: [Chapter 4, the pipeline](04-the-pipeline.md)
