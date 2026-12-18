# Chapter 1: Build a small REST API, properly

> 45 minutes, most of it typing. New to `@RestController`? Read
> [L01, chapter 2](../../L01-ci-quality/course/02-your-first-rest-controller.md) first.

You will build the menu of a café. The bank comes later, in the exercise, and you will do that one alone. The
café is your playground: break it, laugh, fix it.

**Set up the playground.** Create the package `io.github.oussamasghaer.labs.l02.cafe` inside this lab's
`src/main/java`. Everything from chapters 1 and 2 goes there. Run it with:

```bash
./gradlew :L02-api-first-security:bootRun
```

Type `curl` commands in **Git Bash** (PowerShell treats the quotes differently). **Delete the whole `cafe`
package before you start the exercise**: an error handler in it would also act on your bank code.

## 1.1 REST: nouns in the URL, verbs in the method

A new developer often designs an API like a list of Java methods:

```
POST /getDrink?id=7
POST /createDrink
POST /deleteDrinkById
```

It works, but every client must learn your private vocabulary. REST uses the vocabulary that HTTP already
has. The URL names a **thing** (a *resource*). The HTTP method says **what to do** with it:

| I want to | Request | Success |
|---|---|---|
| See the menu | `GET /api/v1/drinks` | 200 + a list |
| See one drink | `GET /api/v1/drinks/7` | 200 + the drink |
| Add a drink | `POST /api/v1/drinks` | 201 + the new drink + its address |
| Replace a drink | `PUT /api/v1/drinks/7` | 200 or 204 |
| Change a part of it | `PATCH /api/v1/drinks/7` | 200 |
| Remove it | `DELETE /api/v1/drinks/7` | 204, no body |

Someone who has never seen your API can now guess half of it. That is the goal. Use the plural (`/drinks`),
and put a version in the path (`/api/v1`) from the first day: one day you will need a v2, and old clients
must keep working.

## 1.2 Safe and idempotent: two words that save money

- **Safe**: it changes nothing. `GET` is safe. Browsers and caches repeat GETs whenever they like, so a GET
  must never delete or create anything.
- **Idempotent**: doing it twice has the same effect as doing it once.

| Method | Safe | Idempotent | The elevator version |
|---|---|---|---|
| GET | yes | yes | Looking at the floor number |
| PUT, DELETE | no | yes | Pressing "floor 3" five times: you still go to floor 3 |
| POST | no | **no** | Pressing "order coffee" five times: five coffees |

Why care? Networks fail. The client sends a POST, the connection drops, and no answer arrives. Was the coffee
ordered? The client cannot know, so it tries again, and maybe it pays twice. With real money this becomes
*the* problem, and later labs solve it with an idempotency key. For now, remember: **POST is not safe to
repeat**.

## 1.3 Two shapes for one drink

```java
record Drink(long id, String name, BigDecimal price) {}       // what we give out

record NewDrink(String name, BigDecimal price) {}             // what we accept
```

Why not one record for both? Because the client must **not choose the id**. If you accept a `Drink`, someone
will send `{"id":1,"price":0.01}` and you must remember to ignore the `id`. If the field does not exist in
`NewDrink`, there is nothing to remember.

Objects made only to travel over the network are called **DTOs** (Data Transfer Objects). The same idea
protects you on the way out: if you return your database object directly, then the day someone adds
`supplierCost` to the table, every customer can read it.

And the price is a `BigDecimal`. With `double`, `0.1 + 0.2` is `0.30000000000000004`. In Java code, always
create it **from text**: `new BigDecimal("2.50")`.

## 1.4 The service: where the rules live

```java
@Service
class MenuService {

    private final Map<Long, Drink> drinks = new ConcurrentSkipListMap<>();   // sorted by id, safe for threads
    private final AtomicLong ids = new AtomicLong();

    MenuService() {
        add(new NewDrink("Espresso", new BigDecimal("2.50")));
        add(new NewDrink("Latte", new BigDecimal("3.80")));
    }

    Drink find(long id) {
        return Optional.ofNullable(drinks.get(id)).orElseThrow(() -> new DrinkNotFoundException(id));
    }

    List<Drink> list(int page, int size) {
        return drinks.values().stream().skip((long) page * size).limit(size).toList();
    }

    Drink add(NewDrink request) {
        boolean exists = drinks.values().stream().anyMatch(d -> d.name().equalsIgnoreCase(request.name()));
        if (exists) {
            throw new DuplicateDrinkException(request.name());
        }
        var drink = new Drink(ids.incrementAndGet(), request.name(), request.price());
        drinks.put(drink.id(), drink);
        return drink;
    }
}

class DrinkNotFoundException extends RuntimeException {
    final long drinkId;

    DrinkNotFoundException(long drinkId) {
        super("No drink with id " + drinkId);
        this.drinkId = drinkId;
    }
}

class DuplicateDrinkException extends RuntimeException {
    DuplicateDrinkException(String name) {
        super("'" + name + "' is already on the menu");
    }
}
```

Look at what is **missing**: no status code, no JSON, no `ResponseEntity`. The service says "there is no such
drink" in the language of the café. Deciding that this means 404 is the web layer's job (chapter 2).

Why `ConcurrentSkipListMap` and not `HashMap`? The service is a singleton (L01, chapter 1), so many threads
use this map at once. Two customers adding a drink at the same millisecond can damage a plain `HashMap`.

<details><summary>Sharp eyes: there is still a race in add(). Can you find it?</summary>

Two threads can both check "does Mocha exist?", both hear "no", and both add it. The map is safe, but *check,
then act* is two steps. Here you could make `add` `synchronized`. With a real database, a `UNIQUE` constraint
is the honest solution: the database is the only place that sees everybody.
</details>

## 1.5 The controller

```java
@RestController
@RequestMapping("/api/v1/drinks")                        // the beginning of every path below
class DrinkController {

    private final MenuService menu;

    DrinkController(MenuService menu) {
        this.menu = menu;
    }

    @GetMapping("/{id}")
    Drink one(@PathVariable long id) {
        return menu.find(id);                            // always 200 if we get here
    }

    @GetMapping
    List<Drink> list(@RequestParam(defaultValue = "0") int page,
                     @RequestParam(defaultValue = "20") int size) {
        return menu.list(page, size);
    }

    @PostMapping
    ResponseEntity<Drink> add(@RequestBody NewDrink request) {
        Drink created = menu.add(request);
        return ResponseEntity
                .created(URI.create("/api/v1/drinks/" + created.id()))   // 201 + Location header
                .body(created);
    }
}
```

`add` returns a `ResponseEntity` because it needs something special: status **201 Created**, and a `Location`
header with the address of the new drink. The client can go straight there. Try it:

```bash
curl -i -X POST http://localhost:8080/api/v1/drinks \
     -H "Content-Type: application/json" \
     -d '{"name":"Mocha","price":4.20}'
```

```http
HTTP/1.1 201
Location: /api/v1/drinks/3
Content-Type: application/json

{"id":3,"name":"Mocha","price":4.20}
```

## 1.6 Why lists need pages

`GET /drinks` with 12 drinks is fine. `GET /transactions` with 40 million rows kills the server, the network
and the phone, in that order. So **every list has a limit, from the first day**. Adding one later breaks the
clients that expect everything.

```
GET /api/v1/drinks?page=0&size=20        drinks 1 to 20
GET /api/v1/drinks?page=1&size=20        drinks 21 to 40
```

The calculation is `skip = page * size`, when the first page is number 0. Two details beginners miss:

- **The order must be fixed.** Without sorting, page 2 may repeat a drink from page 1.
- **The client needs the total**, to show "page 1 of 8". So a real answer is an object, not a bare list:

```json
{ "content": [ … ], "page": 0, "size": 20, "totalElements": 148 }
```

An object has another advantage: you can add a field later. You cannot add a field to a bare list.

## 1.7 Now be a bad customer

Predict the status code of each one, then run it:

```bash
curl -i http://localhost:8080/api/v1/drinks/99
curl -i http://localhost:8080/api/v1/drinks/abc
curl -i "http://localhost:8080/api/v1/drinks?size=-5"
curl -i -X POST http://localhost:8080/api/v1/drinks -H "Content-Type: application/json" -d '{"name":"","price":-1}'
curl -i -X POST http://localhost:8080/api/v1/drinks -H "Content-Type: application/json" -d '{"name":"Latte","price":3}'
```

<details><summary>What really happens</summary>

| # | Status | Is it right? |
|---|---|---|
| 1 | **500** | No. The client asked for something that is not there. That is 404 |
| 2 | 400 | Yes. "abc" is not a number, and Spring noticed |
| 3 | **500** | No. The Java stream refuses a negative limit, and we blame ourselves for it |
| 4 | **201** | Terrible. We now sell a nameless drink, and *we pay the customer* 1 euro |
| 5 | **500** | No. Latte exists already. That is a conflict, 409 |

One of five is right. The happy path took us ten minutes. Most of the work in an API is what happens when
people do it wrong, and that is the next chapter.
</details>

## Say it in your own words

1. Why is `POST /createDrink` a poor design? (1.1)
2. Which methods can a client safely repeat after a network error? (1.2)
3. Why two records, `Drink` and `NewDrink`? (1.3)
4. Why does `MenuService` know nothing about 404? (1.4)

Next: [Chapter 2, validation and errors](02-validation-and-errors.md)
