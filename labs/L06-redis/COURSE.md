# L06 — Redis: cache, rate limiter, idempotency keys: course

> Start here. About 3 h 15 in total. You need `@RestController` and status codes from
> [L02](../L02-api-first-security/COURSE.md). Docker Desktop must be running.

## The story

Every morning at eight, thousands of people open the app of their bank and look at their balance. Most look again
five minutes later. One buggy client asks 200 times a second. And in a train tunnel, somebody presses "Send" twice,
because the first time nothing happened.

Three problems: too many reads, too many requests, and the same request twice. Redis helps with all three, and it
needs only five commands. The difficult part is not Redis. It is to know when the fast answer is a wrong answer.

You learn it first in a café, with a price board, a bouncer and a nervous customer. Then you build the bank's
version alone.

## The chapters

| # | Chapter | After it you can | Time |
|---|---|---|---|
| 1 | [Redis with your bare hands](course/01-redis-by-hand.md) | Use the five commands, and explain "atomic" | 30 min |
| 2 | [The board on the wall: caching](course/02-the-cache.md) | Build a cache, and know when it lies | 50 min |
| | *Do steps 1 to 3 of [EXERCISE.md](EXERCISE.md)* | | |
| 3 | [The bouncer](course/03-the-bouncer.md) | Limit a client over several copies of the app | 35 min |
| | *Do step 4* | | |
| 4 | [The button pressed twice](course/04-the-button-pressed-twice.md) | Make a repeated request harmless | 50 min |
| | *Do step 5* | | |
| 5 | [When the board falls off the wall](course/05-when-the-board-falls.md) | Decide what happens when Redis is full or gone | 30 min |
| | *Do step 6 and the measurements* | | |

**Advice:** finish the whole café first, and then do the exercise in one go. You only have to clean up once.

## How to use it

- **Type the café code**, do not copy it. Your fingers remember things your eyes skip.
- **Predict first.** Answer every question before you open the hidden part.
- **Clean up before you work on the bank**, because both use the same database and the same migration numbers:
  move the `cafe` package and the café files in `db/migration` out of `src`, then run
  `docker compose down -v` and `docker compose up -d` in this folder. The `-v` deletes the database, so that Flyway
  starts from zero.
- The café never shows the bank's solution. Where the bank is different, the chapter tells you *what* is
  different and leaves the *how* to you.

## When you are stuck in the exercise

| Symptom | Go to |
|---|---|
| `Migration checksum mismatch` or tables of the café in your database | "How to use it", above |
| The balance is still the old one after a deposit | Chapter 2, sections 2.5 and 2.6 |
| A key has the TTL `-1` | Chapter 1, section 1.3 |
| The limiter blocks a client for ever | Chapter 3, section 3.4 |
| The filter runs, but the controller is never reached | Chapter 3, section 3.6 |
| The deposit is applied more than once with parallel requests | Chapter 4, section 4.4 |
| The 24 hour check fails after a finished deposit | Chapter 4, section 4.5 |

## Interview questions

1. **Cache-aside vs write-through?** Aside: app loads on miss, simple, may serve stale data until TTL or eviction. Through: writes go to both, fresher, slower writes.
2. **How do you keep a cache consistent with the database?** Evict after commit, short TTLs, or CDC-driven invalidation; accept bounded staleness for non-critical reads.
3. **What is a cache stampede and how do you prevent it?** Many misses at once; use a lock (`SET NX`) for the loader, request coalescing, or early random refresh.
4. **Why is Redis fast?** In memory, single-threaded command execution (no locks), simple data structures, efficient protocol.
5. **Is Redis durable?** Optional: RDB snapshots and AOF logs. Even with AOF `everysec` you can lose about a second.
6. **Fixed window vs sliding window vs token bucket?** Fixed is simple but allows bursts at edges; sliding is precise but costs more memory; token bucket allows controlled bursts.
7. **Why must an idempotency key be stored atomically?** Two concurrent retries would otherwise both pass the check and both execute.
8. **What do you store with an idempotency key?** Status, a fingerprint of the request, and the response to replay.
9. **How long do you keep idempotency keys?** Longer than the client's retry horizon; 24 h is common (Stripe uses 24 h).
10. **What happens when Redis is down?** Decide per use: cache falls back to the DB, the limiter usually fails open, idempotent writes should fail closed (refuse) rather than risk duplicates.

## Further reading (in this order)

1. Redis documentation, data types and commands: https://redis.io/docs/latest/develop/data-types/ and https://redis.io/docs/latest/commands/set/
2. Spring Data Redis reference: https://docs.spring.io/spring-data/redis/reference/
3. Spring Boot reference, "Caching": https://docs.spring.io/spring-boot/reference/io/caching.html
4. Redis, key eviction policies: https://redis.io/docs/latest/develop/reference/eviction/
5. IETF draft "The Idempotency-Key HTTP Header Field": https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/
6. Stripe API, "Idempotent requests": https://docs.stripe.com/api/idempotent_requests
7. Bucket4j documentation: https://bucket4j.com/
