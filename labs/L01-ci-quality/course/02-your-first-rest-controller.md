# Chapter 2: The REST controller, line by line

> 30 minutes. Keep the app running in one terminal: `./gradlew :L01-ci-quality:bootRun`.
> Type the `curl` commands in **Git Bash**. In Windows PowerShell, `curl` is a different command: write
> `curl.exe` there.

## 2.1 HTTP is two text messages

Before any annotation, look at what really travels on the network. The client sends:

```http
GET /accounts/ACC-000001 HTTP/1.1
Host: localhost:8080
Accept: application/json
```

The server answers:

```http
HTTP/1.1 200
Content-Type: application/json

{"accountId":"ACC-000001","customerId":"CUS-00001", ...}
```

That is all HTTP is. A **request** has a method, a path, headers and sometimes a body. A **response** has
a status code, headers and sometimes a body. See it yourself (`-v` shows both messages):

```bash
curl -v http://localhost:8080/accounts/ACC-000001
```

A controller has one job: **translate between HTTP and Java**. Take text from the request, turn it into
Java values, call a Java method, and turn the result back into text.

## 2.2 The whole class

```java
@RestController                                              // (1)
public class AccountController {

    private final AccountRepository repository;              // (2)

    public AccountController(AccountRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/accounts/{accountId}")                     // (3)
    public ResponseEntity<Account> byId(@PathVariable String accountId) {   // (4)
        return ResponseEntity.of(repository.findById(accountId));           // (5)
    }
}
```

1. **`@RestController`** is `@Controller` plus `@ResponseBody`. `@Controller` says "this class answers web
   requests". `@ResponseBody` says "what I return **is** the answer, write it as JSON". Without it,
   Spring treats a returned `"hello"` as the *name of an HTML page* to look for.
2. Constructor injection, from chapter 1.
3. **`@GetMapping`** registers a rule: "a GET on a path of this shape calls this method". `{accountId}` is
   a hole in the path.
4. **`@PathVariable`** takes the text in that hole and passes it as a parameter.
5. **`ResponseEntity`** is the full response: status, headers and body. Section 2.6 explains this line.

## 2.3 The journey of one request

```mermaid
sequenceDiagram
    participant C as curl
    participant T as Tomcat
    participant D as DispatcherServlet
    participant A as AccountController
    participant R as AccountRepository
    C->>T: GET /accounts/ACC-000001
    T->>D: hands over the request on a worker thread
    D->>D: which method matches GET /accounts/{accountId}?
    D->>D: accountId = "ACC-000001"
    D->>A: byId("ACC-000001")
    A->>R: findById("ACC-000001")
    R-->>A: Optional with the account
    A-->>D: ResponseEntity 200 + Account
    D->>D: Account to JSON (Jackson)
    D-->>C: 200 {"accountId":"ACC-000001", ...}
```

The **DispatcherServlet** is the receptionist. Every request arrives at its desk. It reads the method and
path, finds the right office, and sends the visitor there with the right papers. One receptionist, for
all your controllers.

Two others help it:

- **Argument resolvers** fill your method's parameters. `@PathVariable`, `@RequestParam` and
  `@RequestBody` each have one.
- **Message converters** turn Java objects into JSON and back. The default one uses **Jackson**.

Interviewers love this question: *"What happens between the HTTP request and your controller method?"* You
can now answer it.

## 2.4 Three ways to receive data

| Where is the data? | Example | Annotation | Use it for |
|---|---|---|---|
| In the path | `/drinks/7` | `@PathVariable` | **Which** thing. Without it the URL makes no sense |
| After the `?` | `/drinks?size=20` | `@RequestParam` | Filters, search, sorting, paging |
| In the body | `{"name":"Latte"}` | `@RequestBody` | Data you send to create or change something |

```java
@GetMapping("/drinks/{id}")
Drink one(@PathVariable long id) { … }                       // the text "7" becomes the number 7

@GetMapping("/drinks")
List<Drink> list(@RequestParam(defaultValue = "20") int size) { … }   // optional, with a default

@PostMapping("/drinks")
Drink add(@RequestBody NewDrink body) { … }                  // JSON becomes a Java object
```

A small test of taste: is it `/drinks/7` or `/drinks?id=7`? Both *work*. The path version is better,
because drink 7 is a thing with its own address, like a house. A filter is not an address.

## 2.5 From object to JSON

You never wrote any JSON code. Jackson reads the record's components and uses their names as keys:

```java
public record Account(String accountId, String customerId, String iban, …) {}
```
```json
{"accountId":"ACC-000001","customerId":"CUS-00001","iban":"LU259992710947775204", …}
```

A **record** suits this job perfectly: immutable, no setters, `equals` and `toString` included.

**The consequence people forget:** your Java names are now a public promise. If you rename `accountId` to
`id`, the code compiles and your tests may pass, but every mobile app that reads `accountId` breaks.
Lab 02 solves this with a contract.

## 2.6 Optional and ResponseEntity

An account might not exist, and the repository is honest about it: it returns `Optional<Account>`, a box
that is either full or empty. The controller must translate both cases to HTTP:

```java
return ResponseEntity.of(repository.findById(accountId));
// full box  -> 200 with the account
// empty box -> 404 with no body
```

It is a shortcut for this longer version:

```java
Optional<Account> found = repository.findById(accountId);
if (found.isPresent()) {
    return ResponseEntity.ok(found.get());        // 200
}
return ResponseEntity.notFound().build();         // 404
```

When do you need `ResponseEntity` at all?

| You want | Return |
|---|---|
| Always 200 with a body | Just the object: `Drink` |
| A different status, or extra headers | `ResponseEntity<Drink>` |

## 2.7 Status codes, the short version

| Family | Meaning | The story |
|---|---|---|
| 2xx | It worked | "Here is your coffee" |
| 4xx | **You** made a mistake | "We don't sell shoes here" |
| 5xx | **We** made a mistake | "The coffee machine is on fire" |

The line between 4xx and 5xx is not decoration. A 5xx can wake up an engineer at night, and it tells
clients "try again later". If you return 500 because a customer typed a wrong id, you wake someone for a
typo.

## 2.8 Play with it

Write down your prediction for **all five** before you run any of them:

```bash
curl -i http://localhost:8080/accounts/ACC-000001
curl -i http://localhost:8080/accounts/ACC-999999
curl -i http://localhost:8080/accounts
curl -i "http://localhost:8080/accounts?iban=LU25%209992%207109%204777%205204"
curl -i -X POST http://localhost:8080/accounts
```

<details><summary>Answers, with the reasons</summary>

| # | Status | Why |
|---|---|---|
| 1 | 200 | The box is full |
| 2 | 404, **empty body** | The box is empty. `ResponseEntity.of` sends no explanation |
| 3 | 400 | The path exists, but `iban` is required. Your method was never called |
| 4 | 200 | `%20` is a space in a URL. The repository removes spaces before searching |
| 5 | 405 | The path exists, but only for GET |

Number 3 returns this body:

```json
{"timestamp":"2026-12-18T11:19:53.575Z","status":400,"error":"Bad Request","path":"/accounts"}
```

It says *that* you made a mistake, but not *which* one. The real reason is only in the server's log:
`Required request parameter 'iban' for method parameter type String is not present`. And number 2
explains nothing at all. A developer using your API would be annoyed, and rightly. Good error answers
are the subject of Lab 02, chapter 2.
</details>

## 2.9 What does not belong in a controller

```java
@PostMapping("/orders")
Order order(@RequestBody NewOrder body) {
    if (body.quantity() > 10) { price = price.multiply(new BigDecimal("0.90")); }   // a business rule
    jdbc.update("insert into orders …");                                            // data access
    …
}
```

It works on Monday. On Friday the same discount is needed for orders that arrive by file, where there is no
HTTP. Now the rule is in two places, and soon they disagree.

| Layer | Its one question | It knows about |
|---|---|---|
| Controller | What did the client ask, and how do I answer in HTTP? | HTTP, JSON |
| Service | What are the rules? | The business |
| Repository | Where is the data? | SQL, files |

A good controller method is boring: receive, call **one** service method, return. This lab has no service
because it has no business rules. Passing straight to the repository is fine *for reading a CSV*. In
Lab 02 you will have rules, so you will want a service.

## Common beginner mistakes

| You see | The usual reason |
|---|---|
| 404 on a path you are sure about | The controller is outside the main class's package, or the path has a typo |
| 415 Unsupported Media Type | You sent a body without `Content-Type: application/json` |
| 400 on a POST | Broken JSON, or text where a number was expected |
| `"hello"` gives an error about a view or template | `@Controller` instead of `@RestController` |
| A field is missing from the JSON | It is a class with no getter. Use a record |

## Say it in your own words

1. What does the DispatcherServlet do? (2.3)
2. `@PathVariable` or `@RequestParam` for "only drinks under 3 euros"? Why? (2.4)
3. What two responses can `ResponseEntity.of(...)` produce? (2.6)
4. Why is a 500 for a wrong id a bad idea? (2.7)

Next: [Chapter 3, tests that tell you why](03-tests-that-tell-you-why.md)
