# Chapter 1: What happens when you press Run

> 20 minutes. Open the lab's `src/main/java` next to this page: you will read real code, not slides.

You start the app. Eleven seconds of log lines scroll past. Then a web server is answering on port
8080, and you never wrote the line `new AccountController(...)`. Nobody in the project did.

So who created it? That question is the whole of Spring. Let's answer it.

## 1.1 The problem Spring solves

Imagine a café with no manager. Every barista hires their own cleaner, buys their own coffee machine
and signs their own milk contract. It works with one barista. With twenty, you have twenty machines.

Java without a framework looks like that:

```java
class DrinkController {
    private final MenuService menu = new MenuService(new DrinkStore("jdbc:postgresql://..."));
}
```

The controller now knows which store exists, how to build it, and the database address. Three problems:

- You cannot test the controller without a database.
- Ten controllers build ten `MenuService` objects, with ten separate states.
- Changing the store means editing every class that says `new`.

The fix is to **ask** for what you need and let somebody else deliver it:

```java
class DrinkController {
    private final MenuService menu;

    DrinkController(MenuService menu) {   // "I need a menu. I don't care how it is made."
        this.menu = menu;
    }
}
```

That is **dependency injection** (DI). It is a big name for "pass it through the constructor".

The somebody who delivers is Spring. It is the café manager: it hires everyone once, and introduces
them to each other.

| Word | Meaning | In the café |
|---|---|---|
| Bean | An object that Spring created and manages | An employee |
| Application context | The container holding all the beans | The staff list |
| Dependency injection | Spring passes beans to the constructors that need them | "Here is your coffee machine" |
| Component scan | Spring searches your packages for annotated classes | Reading the job applications |
| Singleton scope | The default: one instance per bean, shared by everyone | One manager, not one per customer |

## 1.2 Read the main class

Open `AccountLookupApplication.java`:

```java
@SpringBootApplication
public class AccountLookupApplication {
    public static void main(String[] args) {
        SpringApplication.run(AccountLookupApplication.class, args);
    }
}
```

`@SpringBootApplication` is three annotations in one:

| Part | What it does |
|---|---|
| `@SpringBootConfiguration` | "This class can define beans" |
| `@ComponentScan` | "Search **this package and everything below it** for my classes" |
| `@EnableAutoConfiguration` | "Look at the libraries I have, and set up sensible defaults" |

Auto-configuration is the part that feels like magic. It is really a long list of `if` statements.
*If* Spring MVC is on the classpath, *then* start a Tomcat web server. *If* a JSON library is there,
*then* convert objects to JSON. *If* you defined your own bean, *then* step back and use yours.

That is why one line in `build.gradle.kts` gives you a web server:

```kotlin
implementation("org.springframework.boot:spring-boot-starter-webmvc")
```

A **starter** has almost no code. It is a shopping list of libraries whose versions work together.

## 1.3 The start-up, step by step

```mermaid
flowchart TD
    A["main() calls SpringApplication.run"] --> B["Scan the package l01 and below"]
    B --> C["Found: AccountRepository, AccountController, StatementLabelFormatter"]
    C --> D["Create AccountRepository: it needs nothing, so it goes first. It loads accounts.csv"]
    D --> E["Create AccountController: it needs an AccountRepository. Pass the one above"]
    E --> F["Auto-configuration starts Tomcat on port 8080"]
    F --> G["Ready: 'Started AccountLookupApplication in ... seconds'"]
```

Spring worked out the order by itself, by reading the constructors.

## 1.4 The labels: @Component and its family

Spring only manages classes that carry a label:

| Annotation | Put it on | Extra effect |
|---|---|---|
| `@Component` | Anything general | None. The basic label |
| `@Service` | Business rules | None. It tells *humans* what the class is for |
| `@Repository` | Data access | Database exceptions can be translated to Spring's own types |
| `@RestController` | Classes that answer HTTP requests | Registers the URLs, writes return values as JSON (chapter 2) |
| `@Configuration` + `@Bean` | Objects from libraries, which you cannot annotate | The method's return value becomes a bean |

The last row matters. You cannot open the source of somebody else's class and add `@Component`. So you
write a method that builds the object:

```java
@Configuration
class CafeConfig {
    @Bean
    Clock clock() {
        return Clock.systemUTC();   // Clock belongs to the JDK, but now it is injectable
    }
}
```

**A record is not a bean.** `Account` in this lab has no annotation, and that is right. Spring manages
the *workers* (controllers, services, repositories). Data such as one account is created by your code,
thousands of times.

## 1.5 Why constructor injection?

You will see older code like this:

```java
@Autowired private MenuService menu;   // field injection: avoid it
```

It works, and it is worse:

- The field cannot be `final`.
- In a plain unit test there is no way to pass a fake `MenuService`, except with reflection.
- The class hides its needs. A constructor with nine parameters looks bad, *and it should*: that class
  does too much. Nine `@Autowired` fields look harmless.

With one constructor you do not even need `@Autowired`. Spring uses it automatically.

## 1.6 Break it on purpose

Reading an error for the first time at 23:00 is painful. Meet it now instead, while it is your idea.

**Experiment 1.** In `AccountRepository.java`, delete the line `@Repository`. Then run:

```bash
./gradlew :L01-ci-quality:bootRun
```

**Predict first:** does it fail when compiling, when starting, or at the first request?

<details><summary>Answer</summary>

When starting. The Java is valid, so it compiles. Then Spring tries to build the controller:

```
APPLICATION FAILED TO START
Parameter 0 of constructor in ...AccountController required a bean of type
'...AccountRepository' that could not be found.
Action: Consider defining a bean of type '...AccountRepository' in your configuration.
```

Read it slowly, because it tells you everything: *which* constructor, *which* parameter (0 is the
first), *which* type. The usual causes, most common first:

1. The annotation is missing.
2. The class is in a package **outside** the main class's package, so the scan never sees it.
3. You asked for an interface and no class implements it.
</details>

Put `@Repository` back.

**Experiment 2.** Start the app in two terminals at the same time.

<details><summary>What you see</summary>

```
Web server failed to start. Port 8080 was already in use.
```

One port, one program. Stop the other one, or start the second on a different port with
`--args='--server.port=8081'`.
</details>

## 1.7 The trap: one bean, many customers

Beans are singletons. Tomcat handles many requests at once, on many threads, and they all use the **same**
controller object. So what is wrong here?

```java
@RestController
class OrderController {
    private String currentCustomer;                       // danger

    @GetMapping("/hello")
    String hello(@RequestParam String name) {
        currentCustomer = name;
        return "Hello " + currentCustomer;
    }
}
```

<details><summary>Answer</summary>

Two customers call at the same moment. Mia's thread writes "Mia". Before it reads the field again, Tom's
thread writes "Tom". Mia gets "Hello Tom". In a café that is funny. In a bank it is a data breach.

**Rule:** beans hold their dependencies (`final` fields), never data about one request. Request data
lives in method parameters and local variables, which every thread has for itself.

Now check `AccountRepository`. It has a field with a list of accounts. Is that a bug? No: it is loaded
once, it is `final`, and `toList()` returns a list nobody can modify. Shared is fine. Shared **and
changing** is the problem.
</details>

## Say it in your own words

Close this page and answer out loud. If you get stuck, go back to the section.

1. Who creates `AccountController`, and how does it get its repository? (1.1, 1.3)
2. Why does adding a starter give you a web server? (1.2)
3. Your new `@Service` is "not found". What are the first two things you check? (1.6)
4. Why must a controller not keep the current customer in a field? (1.7)

Next: [Chapter 2, the REST controller](02-your-first-rest-controller.md)
