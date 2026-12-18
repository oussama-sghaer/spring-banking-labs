# Chapter 2: When things go wrong: validation and the error API

> 50 minutes. The most useful chapter of this lab for daily work. Continue in your `cafe` package.

Think of the worst error message you ever got. Probably "An error occurred". No reason, no hint, nothing to
do. Now imagine you are a mobile developer, it is late, and the API you depend on says:

```json
{"timestamp":"2026-12-18T11:19:48.745Z","status":400,"error":"Bad Request","path":"/api/v1/drinks"}
```

*What* is bad about my request? This chapter turns that into an answer a person, **and** a program, can use.

## 2.1 Two kinds of "wrong"

| | Validation | Business rule |
|---|---|---|
| Question | Does this request make sense at all? | Is it allowed *now*, with the data we have? |
| Example | The price is negative | This drink is already on the menu |
| Needs stored data? | No | Yes |
| Where | At the door: the controller's parameters | In the service |
| Typical status | 400 | 404, 409, 422 |

Check the first kind at the door, before anything else runs. Then the service can trust what it receives.

## 2.2 Validation: rules as annotations

```java
record NewDrink(
        @NotBlank @Size(max = 40) String name,
        @NotNull @Positive BigDecimal price) {}
```

| Annotation | Accepts | Careful |
|---|---|---|
| `@NotNull` | Anything except `null` | Accepts `""` |
| `@NotEmpty` | At least one character | Accepts `"   "` |
| `@NotBlank` | At least one *visible* character | What you want for names |
| `@Positive`, `@Min`, `@Max` | Numbers in a range | `null` **passes**. Add `@NotNull` |
| `@Size` | A length in a range | `null` passes here too |
| `@Pattern` | Text matching a regular expression | `null` passes here too |

These annotations are only *notes on a wall*. Nobody reads them until you say **`@Valid`**:

```java
@PostMapping
ResponseEntity<Drink> add(@Valid @RequestBody NewDrink request) { … }
//                        ^^^^^^ without this word, nothing is checked
```

Forgetting `@Valid` is the classic bug here. There is no warning, and everything is simply accepted.

For simple parameters, put the rule directly on them, with no `@Valid`:

```java
@GetMapping
List<Drink> list(@RequestParam(defaultValue = "0") @Min(0) int page,
                 @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) { … }
```

Run the nameless drink again: **400**, and your method was never called. But the body still does not say what
was wrong. First we need a shape for errors.

## 2.3 One shape for every error: Problem Details

Every company used to invent its own: `{"error":…}`, `{"message":…}`, `{"code":17}`. Clients needed different
code for each. **RFC 9457** is the standard answer to this. An error is a JSON object with known fields, and
its content type is `application/problem+json`:

```json
{
  "type": "https://cafe.example/problems/drink-not-found",
  "title": "Drink not found",
  "status": 404,
  "detail": "No drink with id 99",
  "drinkId": 99
}
```

| Field | For whom | Content |
|---|---|---|
| `type` | Programs | A stable name for this *kind* of problem. Clients can do `if (type == …)` |
| `title` | People | A short name. The same for every problem of this kind |
| `status` | Both | The HTTP status again, useful in logs |
| `detail` | People | What happened *this time* |
| `instance` | Support | Optional: identifies this one occurrence |
| anything else | Programs | Your own fields, such as `drinkId` |

`type` does not have to be a page that exists. It is an identifier that looks like a URL. If you leave it
out, the meaning is `about:blank`: "nothing more to say than the status code".

Spring has a class for this, `ProblemDetail`. To get it for Spring's **own** errors too, put this
in `src/main/resources/application.yml` (create the file if it is not there):

```yaml
spring:
  mvc:
    problemdetails:
      enabled: true
```

The same bad request (`/drinks/abc`), before and after:

```json
{"timestamp":"…","status":400,"error":"Bad Request","path":"/api/v1/drinks/abc"}

{"detail":"Failed to convert 'id' with value: 'abc'","status":400,"title":"Bad Request"}
```

## 2.4 From exception to answer: @RestControllerAdvice

`DrinkNotFoundException` still gives 500, because Spring has no idea what it means. You could catch it in
every controller method:

```java
try { return ResponseEntity.ok(menu.find(id)); }
catch (DrinkNotFoundException e) { return ResponseEntity.status(404)… }     // in 30 methods? No.
```

Instead, write the translation **once**, in a class that stands behind all the controllers:

```java
@RestControllerAdvice
class ApiErrors {

    @ExceptionHandler
    ProblemDetail notFound(DrinkNotFoundException e) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        problem.setTitle("Drink not found");
        problem.setType(URI.create("https://cafe.example/problems/drink-not-found"));
        problem.setProperty("drinkId", e.drinkId);
        return problem;
    }

    @ExceptionHandler
    ProblemDetail duplicate(DuplicateDrinkException e) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
        problem.setTitle("Drink already exists");
        return problem;
    }
}
```

```mermaid
sequenceDiagram
    participant C as Client
    participant D as DispatcherServlet
    participant K as DrinkController
    participant M as MenuService
    participant E as ApiErrors
    C->>D: GET /drinks/99
    D->>K: one(99)
    K->>M: find(99)
    M--xK: throws DrinkNotFoundException
    K--xD: the controller does not catch it, it flies on
    D->>E: who can handle DrinkNotFoundException?
    E-->>D: ProblemDetail, status 404
    D-->>C: 404 application/problem+json
```

The advice is the café's complaints desk. The baristas do not argue with customers. They pass the problem on,
and one desk always answers politely and in the same format.

**How does Spring choose the method?** By the parameter type, and the most specific one wins. In one advice
class, a handler for `Exception` only receives what no other handler wanted.

Run the five bad requests from chapter 1 again. 404 and 409 are now correct, and the controller has not one
line of error handling.

## 2.5 Tell the client which field is wrong

For a failed `@Valid`, Spring throws `MethodArgumentNotValidException`. By default the answer is only
`"detail":"Invalid request content."`. A form on a phone needs to know *which field* to paint red. Spring
offers a base class that already handles its own exceptions, and you override the part you want to improve:

```java
@RestControllerAdvice
class ApiErrors extends ResponseEntityExceptionHandler {

    // … the two handlers from above …

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {

        ProblemDetail problem = ex.getBody();
        problem.setTitle("Invalid request");
        problem.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
                .map(e -> Map.of("field", e.getField(), "message", String.valueOf(e.getDefaultMessage())))
                .toList());
        return handleExceptionInternal(ex, problem, headers, status, request);
    }
}
```

```json
{
  "title": "Invalid request",
  "status": 400,
  "detail": "Invalid request content.",
  "errors": [
    { "field": "price", "message": "must be greater than 0" },
    { "field": "name",  "message": "must not be blank" }
  ]
}
```

(The order of the errors is not fixed.) It reports **all** of them together. Nobody likes fixing a form one error at a time.

**Surprise:** on a computer set to French, you may read `doit être supérieur à 0`. The messages follow the
language of the request, and when the request names none, the language of the *server*. So tests should check
`field`, not `message`. If your message must always be the same, write it yourself:
`@Positive(message = "must be greater than 0")`.

## 2.6 The errors you did not expect

Something will break that you never imagined. What may the client see?

```java
@ExceptionHandler
ProblemDetail unexpected(Exception e) {
    log.error("Unexpected error", e);                                        // everything, for us
    return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
            "Something went wrong on our side.");                            // nothing, for them
}
```

(Add `private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);`, both from `org.slf4j`.)

Never put `e.getMessage()` in a 500. Imagine the message is `cannot connect to db-prod-3 as user admin`. A
stack trace tells an attacker your table names, library versions and file paths.

And never forget the `log.error`. With this handler and no log, every bug in your system becomes invisible:
the client sees a polite sentence, and you see nothing.

### Two traps in the catch-all

**Trap 1: it can eat your security.** In chapter 5 you will protect methods with `@PreAuthorize`. When access
is refused, Spring throws `AccessDeniedException`, and a filter *outside* the controllers turns it into a
403. But your catch-all stands closer and grabs it first. We ran it: a forbidden request came back as **500**
instead of 403. The cure is to let that one exception fly on:

```java
@ExceptionHandler
void denied(AccessDeniedException e) {     // from org.springframework.security.access
    throw e;                               // not for this desk: Spring Security will answer 403
}
```

(It only compiles once Spring Security is in the project, in chapter 5.)

**Trap 2: the same rule can fail in two ways.** If somebody puts `@Validated` on the controller *class* (or
on an interface it implements), Spring uses an older validation mechanism. A bad `size` then throws
`jakarta.validation.ConstraintViolationException`, which Spring does not treat as a client error:

| Controller | `?size=500` gives |
|---|---|
| `@Max(100)` on the parameter | 400 |
| The same, plus `@Validated` on the class or interface | **500** |

Remember this table. Generated code likes to write `@Validated` (chapter 3), and then you need a handler for
that exception too.

## 2.7 Which status for which problem?

```mermaid
flowchart TD
    A{"Whose fault is it?"} -->|"ours"| S500["500"]
    A -->|"the client's"| B{"Do we know who it is?"}
    B -->|"no, or a bad token"| S401["401"]
    B -->|"yes"| C{"Are they allowed?"}
    C -->|"no"| S403["403"]
    C -->|"yes"| D{"Is the request well formed and valid?"}
    D -->|"no"| S400["400"]
    D -->|"yes"| E{"Does the thing exist?"}
    E -->|"no"| S404["404"]
    E -->|"yes, but it clashes with the current state"| S409["409"]
```

Some teams use **422** for "I understand it, but a rule says no". Choose one convention, write it down, and be
consistent. Consistency matters more than winning the 400-or-422 debate.

## 2.8 Test the unhappy paths

```java
@WebMvcTest(DrinkController.class)
@Import(MenuService.class)
class DrinkErrorsTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void should_answer_404_with_a_problem_for_an_unknown_drink() throws Exception {
        mvc.perform(get("/api/v1/drinks/99"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Drink not found"));
    }

    @Test
    void should_name_the_invalid_field() throws Exception {
        mvc.perform(post("/api/v1/drinks").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "", "price": 2}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"));
    }
}
```

To run it, add `testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")` to this lab's
build file. `@WebMvcTest` picks up `@RestControllerAdvice` classes by itself.

## 2.9 Challenge, without a solution

The café closes at night. `POST /api/v1/orders` at 23:00 must fail. Decide and build:

1. Is that validation or a business rule? Which class throws?
2. Which status? Argue for it in one sentence.
3. Which extra field would help a mobile app show something useful?

Then test your own answer: send the order at 23:00, read the JSON, and ask whether you could build a good
screen with only that information.

## Say it in your own words

1. What happens if you write `@NotBlank` but forget `@Valid`? (2.2)
2. What is the difference between `title` and `detail`? (2.3)
3. How does an exception thrown in a service become a 404? (2.4)
4. Why can a catch-all handler turn a 403 into a 500? (2.6)
5. What must never appear in a 500 answer, and where does it go instead? (2.6)

Next: [Chapter 3, the contract comes first](03-the-contract-comes-first.md)
