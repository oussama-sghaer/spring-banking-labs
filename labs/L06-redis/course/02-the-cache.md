# Chapter 2: The board on the wall: caching

> 50 minutes. Making things fast is easy. Not telling lies afterwards is the hard part.

## 2.1 Set up the playground

Create the package `io.github.oussamasghaer.labs.l06.cafe` in this lab's `src/main/java`. In `build.gradle.kts`
(also step 1 of the exercise):

```kotlin
implementation("org.springframework.boot:spring-boot-starter-data-redis")
implementation("org.springframework.boot:spring-boot-starter-jdbc")
implementation("org.springframework.boot:spring-boot-starter-flyway")
implementation("org.flywaydb:flyway-database-postgresql")
runtimeOnly("org.postgresql:postgresql")
```

`src/main/resources/application.yml`:

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5435/accounts
    username: lab
    password: lab-local
  data:
    redis:
      host: localhost
      port: 6379
```

`src/main/resources/db/migration/V1__drink.sql` (Flyway runs it once, at the start):

```sql
create table drink (
    id          text   primary key,
    price_cents bigint not null
);
insert into drink values ('latte', 400), ('espresso', 250);
```

## 2.2 A slow folder

```java
// PriceRepository.java
@Repository
class PriceRepository {

    private final JdbcClient jdbc;

    PriceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Long> find(String drink) {
        return jdbc.sql("select price_cents from drink, pg_sleep(0.3) where id = :id")
                .param("id", drink).query(Long.class).optional();
    }

    void change(String drink, long priceCents) {
        jdbc.sql("update drink set price_cents = :price where id = :id")
                .param("price", priceCents).param("id", drink).update();
    }
}
```

`pg_sleep(0.3)` makes the query slow on purpose. Our table has two rows, and a real one has millions, on another
machine, behind a busy network. We only imitate that.

## 2.3 Cache-aside

The idea in three steps: ask the board. If it is not there, walk to the office, **and write it on the board on
the way back**.

```java
// PriceService.java
@Service
class PriceService {

    private static final Duration ONE_MINUTE = Duration.ofMinutes(1);

    private final PriceRepository prices;
    private final StringRedisTemplate redis;

    PriceService(PriceRepository prices, StringRedisTemplate redis) {
        this.prices = prices;
        this.redis = redis;
    }

    Optional<Long> priceOf(String drink) {
        String cached = redis.opsForValue().get(key(drink));
        if (cached != null) {
            return Optional.of(Long.valueOf(cached));
        }
        Optional<Long> price = prices.find(drink);
        price.ifPresent(p -> redis.opsForValue().set(key(drink), p.toString(), ONE_MINUTE));
        return price;
    }

    void change(String drink, long priceCents) {
        prices.change(drink, priceCents);
    }

    private static String key(String drink) {
        return "price:" + drink;
    }
}
```

```java
// PriceController.java
@RestController
@RequestMapping("/cafe/prices")
class PriceController {

    private final PriceService prices;

    PriceController(PriceService prices) {
        this.prices = prices;
    }

    @GetMapping("/{drink}")
    ResponseEntity<Long> price(@PathVariable String drink) {
        return ResponseEntity.of(prices.priceOf(drink));
    }

    @PutMapping("/{drink}/{priceCents}")
    void change(@PathVariable String drink, @PathVariable long priceCents) {
        prices.change(drink, priceCents);
    }
}
```

`StringRedisTemplate` is your `redis-cli` in Java. `opsForValue().get(…)` is `get`, and `set(key, value, duration)`
is `set … ex`. Spring Boot builds it from your `application.yml`.

```bash
./gradlew :L06-redis:bootRun
```

Ask three times, and let curl show the time:

```bash
for i in 1 2 3; do curl -s -w '  %{time_total}s\n' localhost:8080/cafe/prices/latte; done
```

```
400  2.088946s
400  0.008377s
400  0.008532s
```

(The very first request also wakes up the application. Later misses take a little more than 0.3 seconds.)

| Word | Meaning |
|---|---|
| **Miss** | Not on the board. The first request |
| **Hit** | On the board. The second and third |
| **Hit ratio** | Hits / all requests. A cache with 5% hits only makes your code complicated |

This pattern is called **cache-aside**, because the cache stands beside the way to the database, and *your code*
does the walking.

## 2.4 The lie

Raise the price, and ask again:

```bash
curl -s -X PUT localhost:8080/cafe/prices/latte/450
curl -s localhost:8080/cafe/prices/latte
```

<details>
<summary><b>Predict first:</b> 400 or 450?</summary>

**400.** The folder says 450. The board still says 400, until the minute is over. This is a **stale** read.
</details>

Is that bad? Ask the owner, not the developer:

| Data | One minute old: acceptable? |
|---|---|
| The opening hours | Of course |
| The price on the website | Perhaps |
| The balance that a customer *looks at* | For a moment, yes |
| The balance that decides whether a payment is allowed | **Never.** Ask the database |

The TTL is your safety net. Whatever goes wrong with the cache, the lie ends after a minute. That is why every
cache entry needs one.

## 2.5 Wipe the board

We can do better than waiting. Whoever changes the price also wipes the board:

```java
void change(String drink, long priceCents) {
    prices.change(drink, priceCents);
    redis.delete(key(drink));
}
```

The next reader misses, walks to the office, and gets 450. Try it.

<details>
<summary><b>Think:</b> why delete the key? Why not write the new price on the board directly?</summary>

Two people change the price at the same moment, to 450 and to 500. The database runs one after the other, and
500 wins. But the two messages to Redis may arrive in the *other* order, and the board says 450. With `delete`
the order does not matter: gone is gone, and the next reader asks the truth.
</details>

## 2.6 The order that everybody gets wrong

Often the change is part of a bigger transaction. (L04, section 1.2 explains `@Transactional`: nobody sees the
changes before the commit.) So people write this:

```java
@Transactional
public void change(String drink, long priceCents) {
    prices.change(drink, priceCents);
    redis.delete(key(drink));
    takeAPhoneCall();                 // the transaction is still open
}

private void takeAPhoneCall() {
    try {
        Thread.sleep(5_000);
    } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
    }
}
```

It looks right: first the database, then the board. Build it, and make a race. Terminal 1 changes the price.
Terminal 2 asks for it, while the phone call is going on:

```bash
curl -s -X PUT localhost:8080/cafe/prices/latte/600      # terminal 1, takes 5 seconds
curl -s localhost:8080/cafe/prices/latte                 # terminal 2, within those 5 seconds
```

Wait until terminal 1 is finished, and ask once more.

<details>
<summary><b>Predict first:</b> what does the last question say?</summary>

Our first price was 450. After the phone call, the database says 600. The board says:

```
450
```

```mermaid
sequenceDiagram
    participant W as Writer
    participant R as Redis
    participant D as Database
    participant X as Reader
    W->>D: price = 600 (not committed)
    W->>R: delete price:latte
    X->>R: get price:latte
    R-->>X: nil
    X->>D: how much?
    D-->>X: the OLD price, the new one is not visible yet
    X->>R: set price:latte = old
    W->>D: commit
    Note over R: the old price, for a whole minute
```

We wiped the board too early. Somebody walked to the office, found the old folder, and wrote the old price on the
clean board.
</details>

The rule: **commit first, then evict.** ("Evict" is the usual word for wiping a cache entry.) In our first
version it was correct by luck: without `@Transactional`, the update is committed at once. With a transaction,
the `delete` must stand *outside* of it: in the caller, or after a block that you run with a
`TransactionTemplate`.

A very small gap remains even then. A reader can read the old price just before the commit, and write it just
after your delete. It needs a lot of bad luck, and the TTL ends it. That is the honest answer in an interview:
*a cache next to a database is never perfectly consistent. You make the window small, and you put a limit on it.*

Now put the correct version from 2.5 back.

## 2.7 Two more traps

**The drink that does not exist.** We do not cache a miss from the database (`ifPresent`). If you did, a new drink
could be "unknown" for a while after you add it. On the other hand, a robot that asks for a million fantasy
drinks walks to the office a million times. Some teams cache "unknown" for a few seconds. Decide it on purpose.

**The stampede.** The latte is asked 500 times a second. Its minute ends. In the next 0.3 seconds 150 requests
miss, and all of them run to the office together. The database, protected until now, falls over. The cure: only
one walks and the others wait a moment. You already know the command for "only one": `set … nx`.

## 2.8 The short way: @Cacheable

Spring can do all this with annotations:

```java
@Cacheable(cacheNames = "price", key = "#drink")
public Optional<Long> priceOf(String drink) { return prices.find(drink); }
```

It is shorter, and you will see it at work often. But the key name, the TTL and the format of the value are now
hidden in a configuration. And it uses the same wrapper as `@Transactional`: a call inside the same class does
not go through the cache. Learn the long way first. Then you know what the short way hides.

## Say it in your own words

1. What are the three steps of cache-aside? (2.3)
2. Why does every cache entry need a TTL, even if you evict? (2.4, 2.6)
3. Why delete the key instead of writing the new value? (2.5)
4. What goes wrong if you evict before the commit? (2.6)
5. What is a cache stampede? (2.7)

You can now do **steps 1 to 3** of [EXERCISE.md](../EXERCISE.md). Before you change to the bank, clean up as
described in [COURSE.md](../COURSE.md), "How to use it".

Next: [Chapter 3, the bouncer](03-the-bouncer.md)
