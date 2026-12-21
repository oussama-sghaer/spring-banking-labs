# Chapter 4: The button pressed twice

> 50 minutes. The part of this lab that saves real money.

## 4.1 One coffee, please. Hello? One coffee, please!

Mia orders a latte on her phone, in a train. She presses *Order*. The train enters a tunnel. The app shows a
spinning circle, and then: "No connection. Try again?"

Was the latte ordered? There are two stories, and on her side they look **exactly the same**:

```mermaid
sequenceDiagram
    participant M as Mia's phone
    participant C as Café
    Note over M,C: Story 1: the request got lost
    M--xC: order a latte
    Note over M,C: Story 2: the answer got lost
    M->>C: order a latte
    Note over C: latte is made
    C--xM: 201 Created
```

If she tries again, she may pay twice. If she does not, she may get no coffee. In L02 you learned the word: `POST`
is **not idempotent**. Now we repair that.

## 4.2 A name for the wish

The café cannot tell "again, because of the tunnel" from "a second latte for Tom". The messages are identical.
Only the phone knows. So the *phone* has to say it: it creates a random token **once per wish**, and sends the
same token with every attempt.

```
POST /cafe/orders
Order-Token: 7f3c…        ← the same for each attempt of this wish
```

Real APIs call this header `Idempotency-Key`. Payment providers such as Stripe use it.

<details>
<summary><b>Predict first:</b> the phone creates a new token for each <i>request</i>. What is it worth then?</summary>

Nothing. Two attempts have two tokens, and look like two wishes. The token must be created when the person presses
the button, and be kept until there is a clear answer.
</details>

## 4.3 The obvious solution, and why it fails

`src/main/resources/db/migration/V2__coffee_order.sql`:

```sql
create table coffee_order (
    id    bigint generated always as identity primary key,
    drink text not null
);
```

```java
// OrderService.java
@Service
class OrderService {

    private static final Duration ONE_DAY = Duration.ofHours(24);

    private final JdbcClient jdbc;
    private final StringRedisTemplate redis;

    OrderService(JdbcClient jdbc, StringRedisTemplate redis) {
        this.jdbc = jdbc;
        this.redis = redis;
    }

    /** @return false if this wish was already handled */
    boolean order(String token, String drink) {
        String key = "order:" + token;
        if (redis.hasKey(key)) {
            return false;
        }
        makeCoffee(drink);
        redis.opsForValue().set(key, "DONE", ONE_DAY);
        return true;
    }

    private void makeCoffee(String drink) {
        jdbc.sql("insert into coffee_order (drink) select :drink from pg_sleep(0.5)").param("drink", drink).update();
    }
}
```

```java
// OrderController.java
@RestController
class OrderController {

    private final OrderService orders;

    OrderController(OrderService orders) {
        this.orders = orders;
    }

    @PostMapping("/cafe/orders/{drink}")
    ResponseEntity<Void> order(@PathVariable String drink, @RequestHeader("Order-Token") String token) {
        return ResponseEntity.status(orders.order(token, drink) ? HttpStatus.CREATED : HttpStatus.CONFLICT).build();
    }
}
```

Looks fine. Order twice with the same token, one after the other: 201, then 409. One latte. Now press the button
like a nervous person, eight times at once:

```bash
for i in $(seq 8); do
  curl -s -o /dev/null -w '%{http_code} ' -X POST -H 'Order-Token: nervous' localhost:8080/cafe/orders/latte &
done; wait
docker compose exec -T postgres psql -U lab -d accounts -c "select count(*) from coffee_order"
```

<details>
<summary><b>Predict first:</b> how many lattes?</summary>

```
201 201 201 201 201 201 201 201
 count
-------
     8
```

All eight looked at the board, and the board was empty. All eight made a coffee. It is Mia and Tom at table 7
again (chapter 1, section 1.5): **look first, then act.**
</details>

This is the kind of bug that passes every test of a developer who clicks once. And do not think that nobody clicks
eight times. Phones, proxies and libraries repeat requests by themselves.

## 4.4 Claim it first

One command that looks *and* acts: `set … nx`. In Java it is called `setIfAbsent`:

```java
boolean order(String token, String drink) {
    String key = "order:" + token;
    if (!redis.opsForValue().setIfAbsent(key, "PENDING", ONE_DAY)) {
        return false;
    }
    try {
        makeCoffee(drink);
    } catch (RuntimeException e) {
        redis.delete(key);
        throw e;
    }
    redis.opsForValue().set(key, "DONE", ONE_DAY);
    return true;
}
```

Eight times again, with a new token:

```
409 409 201 409 409 409 409 409
 count
-------
     1
```

One latte. Exactly one request got the `OK` from Redis, and only that one may enter the kitchen.

| Line | Why |
|---|---|
| `setIfAbsent(…, "PENDING", …)` | Claim the wish, **before** the work |
| `catch … delete` | The coffee machine is broken: give the token back, or Mia can never try again |
| `set(…, "DONE", …)` | Now it is really finished |

(In L03 you learned to mark the work as done *after* it has succeeded. Is this not the opposite? No: there are two
marks. `PENDING` says "somebody is working on it", and `DONE` says "it is finished". The first one stops the
twins, and only the second one is a promise.)

## 4.5 What should Mia see?

Our café answers `409 Conflict` to every repetition. That protects the café, but think of Mia in the train. Her
first request worked, the answer got lost, and now she reads "conflict". Did she get a coffee or not?

A good API gives her **the first answer again**. For her phone, it looks as if the first attempt had worked. That
is what the bank's contract wants, and it needs three improvements. We tell you *what*, and you find out *how*:

1. **Remember the answer.** The value in Redis is only text. What do you have to store with `DONE`, so that you
   can send the same body again?
2. **Say "please wait".** While the first request is still running, there is no answer to repeat. That is the one
   moment where 409 is right.
3. **Notice a mix-up.** The same token arrives, but with *another* drink. That is not a repetition. It is a bug
   in the client. If you sent the old answer, it would believe that the second drink was ordered. So you must be
   able to recognise a different request. You do not need the whole old body for that: a **hash** of it is
   enough, a short fingerprint.

<details>
<summary><b>A hint about the end date</b></summary>

You write the key twice: first the claim, then the result. What does a second `set` do with the end date? (Chapter
1, section 1.3.) The check looks at the TTL after a finished deposit.
</details>

## 4.6 The power cut, of course

You have done L03, so you already ask yourself: and if the app dies between the claim and the `DONE`?

<details>
<summary><b>Predict first:</b> what does Mia get when she tries again?</summary>

`PENDING` stays on the board. Nobody will finish it, and the `catch` did not run, because the app is dead. For 24
hours every attempt gets "please wait". And you do not know if the coffee was made: the crash may have come
*before* or *after* the insert.
</details>

The reason is an old friend: Redis and PostgreSQL are two systems, and no transaction covers both (L04, chapter 1).
So for the last bit of safety, the token must also be in the **database**, in the same transaction as the coffee:

```sql
alter table coffee_order add column token text unique;
```

Now even if everything else fails, the database refuses the second coffee with the same token. Then you may give
the claim a short life, for example one minute, because a second attempt is not dangerous any more.

| | Redis | Unique column in the database |
|---|---|---|
| Speed | Very fast, before any real work | Only at the end |
| Stops parallel twins | Yes | Yes, but both have done the work |
| Survives everything | No | **Yes** |

Serious payment systems use both: Redis as the fast guard at the door, and the database as the last word. For the
exercise, Redis alone is accepted. Say in your README what is missing. That sentence is worth more in an interview
than the code.

## Say it in your own words

1. Why can the café not tell a repeated request from a second wish? (4.2)
2. Why did eight parallel requests make eight coffees? (4.3)
3. What do `PENDING` and `DONE` each stop or promise? (4.4)
4. Why is the first answer better than a 409 for a repeated request? (4.5)
5. Why does Redis alone not give a full guarantee? (4.6)

You can now do **step 5** of [EXERCISE.md](../EXERCISE.md).

Next: [Chapter 5, when the board falls off the wall](05-when-the-board-falls.md)
