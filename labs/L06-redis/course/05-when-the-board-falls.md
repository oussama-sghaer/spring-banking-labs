# Chapter 5: When the board falls off the wall

> 30 minutes, with two experiments. Redis can be full, and Redis can be gone. Decide before it happens.

## 5.1 A full board

Memory is expensive, and it ends. What does Redis do when it is full? You choose, with one setting:

| `maxmemory-policy` | When full | In the café |
|---|---|---|
| `noeviction` | Refuses new writes, with an error | "No space. I write nothing more" |
| `allkeys-lru` | Throws away keys that were not used for a long time | "I wipe the old stuff, nobody looks at it" |
| `volatile-lru` | The same, but only keys that have an end date | |

For a cache, `allkeys-lru` is perfect. A lost price is only a longer walk.

<details>
<summary><b>Predict first:</b> and what about the order tokens of chapter 4?</summary>

Try it. We write one token, give Redis very little memory, and fill it with junk:

```bash
docker compose exec redis redis-cli set order:mia DONE ex 86400
docker compose exec redis redis-cli config set maxmemory 3mb
docker compose exec redis redis-cli config set maxmemory-policy allkeys-lru
docker compose exec redis redis-benchmark -q -t set -n 200000 -r 200000 -d 100
docker compose exec redis redis-cli get order:mia
```

```
(nil)
```

The token is gone. No error, no log line. If Mia's phone tries again now, she gets, and pays, a second coffee.
</details>

Now the same with `noeviction`:

```bash
docker compose exec redis redis-cli flushall
docker compose exec redis redis-cli config set maxmemory-policy noeviction
docker compose exec redis redis-cli set order:mia DONE ex 86400
docker compose exec redis redis-benchmark -q -t set -n 200000 -r 200000 -d 100
docker compose exec redis redis-cli get order:mia
```

```
Error from server: OOM command not allowed when used memory > 'maxmemory'.
"DONE"
```

This time the junk writer is stopped with an error, and Mia's token is safe. If a new order arrives while Redis is
full, it gets that same error, loudly. **For tokens, a loud error is better than a silent forgetting.**

So a cache and a memory want opposite settings. In a serious system they live in **two different Redis
instances**. In this lab there is one, set to `noeviction`: read the comment in
[docker-compose.yml](../docker-compose.yml).

Clean up. The first line empties the board, the second brings the original settings back:

```bash
docker compose exec redis redis-cli flushall
docker compose restart redis
```

## 5.2 A missing board

Now the bigger question. Stop Redis, and ask for the price:

```bash
docker compose stop redis
curl -s -o /dev/null -w '%{http_code} %{time_total}s\n' localhost:8080/cafe/prices/latte
```

```
500 60.040795s
```

A whole **minute** of waiting, and then an error. Think about that. The price is in PostgreSQL, and PostgreSQL is fine. The board was only there to make things
*faster*, and now it makes everything *impossible*. We took a helper and turned it into a second thing that can
break the shop.

There is no single right answer for "Redis is down". There is one answer **per use**:

| Use | When Redis is down | Why |
|---|---|---|
| Cache | Go to the database | Slower, but correct |
| Rate limiter | Usually let everybody in (*fail open*) | A missing counter should not close the shop |
| Order tokens | **Refuse** (*fail closed*), or trust the unique column | Better no coffee than a double payment |

The cache version, in `PriceService`:

```java
private String readBoard(String drink) {
    try {
        return redis.opsForValue().get(key(drink));
    } catch (DataAccessException e) {
        log.warn("Redis is not available, asking the database: {}", e.getMessage());
        return null;
    }
}
```

`DataAccessException` is Spring's common parent for problems with a data store, so both "connection refused" and "no
answer in time" are caught. Writing to the board needs the same protection.

And set a **short timeout**. You have just seen the default patience of the client: 60 seconds. With a few hundred
waiting requests, the whole app stands still, because of a helper:

```yaml
spring:
  data:
    redis:
      timeout: 200ms
      connect-timeout: 200ms
```

Careful: "go to the database" means that the database suddenly gets *all* the traffic. If it only survives thanks
to the cache, you have to know that before the bad day. Test it once, on purpose, on a quiet day.

## 5.3 Does Redis forget everything after a restart?

Not necessarily. It can write to disk, in two ways:

| | RDB | AOF |
|---|---|---|
| Idea | A photo of the whole board, from time to time | A diary of every change |
| You can lose | Everything since the last photo | About one second, with the usual setting |
| Good for | Caches, backups | Tokens, counters |

"About one second" sounds small. It means: after a crash, a token that was written half a second earlier may be
missing. That is one more reason for the unique column from section 4.6.

## 5.4 Is it worth it? Measure

Redis counts hits and misses by itself:

```bash
docker compose exec redis redis-cli info stats | grep keyspace
```

`keyspace_hits / (keyspace_hits + keyspace_misses)` is your hit ratio. In the exercise you measure it, and the
time with and without the cache.

A cache is a trade: you get speed, and you pay with lies, with one more system, and with code that is harder to
understand. So the first question is always: **can I make the query itself faster?** A missing index (lab L09)
costs one line, and it never shows an old price.

## 5.5 Challenge, without a solution

The café shows "croissants left: 3" on its website, from a cache. On Sunday 40 people buy the last three.

1. Which mistake did somebody make? (Section 2.4 has a table that helps.)
2. Which part may use the cache, and which part must never use it?
3. Can `decr` in Redis solve it alone? What happens to the count after a restart?

## Say it in your own words

1. Why do a cache and a token store need different eviction policies? (5.1)
2. What should happen to each of the three uses when Redis is down? (5.2)
3. Why is a short timeout important for a cache? (5.2)
4. What should you try before you add a cache? (5.4)

Now clean up as described in [COURSE.md](../COURSE.md), and finish **step 6** and the measurements of
[EXERCISE.md](../EXERCISE.md).
