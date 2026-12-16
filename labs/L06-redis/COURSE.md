# L06 — Redis: cache, rate limiter, idempotency keys: course

> Read this before EXERCISE.md. Time: about 3 hours of reading and trying the examples.
> Tools: Redis 8.6, Spring Boot 4.2 (Spring Data Redis, Lettuce), PostgreSQL 18.

## 1. Why it exists

Three problems every banking API meets, and Redis answers all three because it is an in-memory,
single-threaded key-value store with atomic commands and per-key expiry:

- **Read load.** A mobile banking app asks for the balance every time the home screen opens. The
  core banking database is expensive and often slow. A **cache** answers repeated reads in well under
  a millisecond.
- **Abuse and overload.** A buggy client or a credential-stuffing bot can send thousands of
  requests a second. A **rate limiter** caps each client, and it must live outside the app so that
  three instances share one counter.
- **Retries.** A phone loses its network after pressing "Send". Did the deposit happen? The client
  retries with the same **Idempotency-Key**; the server must answer with the first result, not move
  the money twice. LedgerFlow M04 uses exactly this for payments.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Cache-aside (lazy loading) | App reads the cache; on a miss reads the DB and fills the cache |
| Write-through | App writes the cache and the DB together on every write |
| Eviction / invalidation | Removing a cache entry so the next read reloads it |
| TTL | Time to live: Redis deletes the key after it (`EXPIRE`, `SET ... EX`) |
| Hit ratio | Hits / (hits + misses). The number that tells you if the cache is useful |
| Stale read | A cached value older than the database |
| Stampede (dog-pile) | Many requests miss the same key at once and all hit the DB |
| Fixed window | Count requests per client per time window; reset when the window ends |
| Sliding window / token bucket | Smoother limiters that avoid bursts at window edges |
| `429 Too Many Requests` + `Retry-After` | The HTTP way to say "slow down, try in N seconds" |
| Idempotency key | Client-generated unique id (UUID) for one business operation |
| Fingerprint | Hash of the request body stored with the key, to detect a reused key with a different request |
| `SET key value NX EX n` | Set only if the key does not exist, with an expiry: an atomic "claim" |
| `maxmemory-policy` | What Redis does when full: `noeviction` refuses writes, `allkeys-lru` drops old keys |
| Lettuce | The Redis client Spring Boot uses by default (non-blocking, thread-safe) |

## 3. How it works

```mermaid
sequenceDiagram
    participant C as Client
    participant F as RateLimitFilter
    participant A as AccountController
    participant R as Redis
    participant P as PostgreSQL
    C->>F: GET /accounts/ACC-1/balance (X-Client-Id: app-1)
    F->>R: INCR ratelimit:app-1 (EXPIRE 60 if 1)
    alt count > 20
        F-->>C: 429 Retry-After: TTL
    else allowed
        F->>A: continue
        A->>R: GET balance:ACC-1
        alt hit
            A-->>C: 200 (from Redis)
        else miss
            A->>P: select balance_minor
            A->>R: SET balance:ACC-1 EX 300
            A-->>C: 200 (from PostgreSQL)
        end
    end
    C->>A: POST /accounts/ACC-1/deposits (Idempotency-Key: k1)
    A->>R: SET idem:k1 PENDING|fp NX EX 86400
    alt claimed
        A->>P: insert deposit + update balance (one transaction)
        A->>R: DEL balance:ACC-1, SET idem:k1 DONE|fp|response KEEPTTL
        A-->>C: 201
    else already there
        A->>R: GET idem:k1
        A-->>C: 201 replayed / 409 pending / 422 other body
    end
```

## 4. Annotated examples

### 4.1 Cache-aside with `StringRedisTemplate`

```java
public Optional<Long> balance(String accountId) {
    String cached = redis.opsForValue().get("balance:" + accountId);        // 1. ask Redis
    if (cached != null) return Optional.of(Long.parseLong(cached));          //    hit
    Optional<Long> fromDb = accounts.balanceOf(accountId);                   // 2. miss: ask PostgreSQL
    fromDb.ifPresent(b -> redis.opsForValue()
            .set("balance:" + accountId, b.toString(), Duration.ofMinutes(5)));  // 3. fill, with a TTL
    return fromDb;                                                            // do not cache "not found" here
}
```

The same with annotations: `@EnableCaching`, `@Cacheable(cacheNames = "balance", key = "#accountId")`
and `@CacheEvict` on the write, backed by `RedisCacheManager` with `entryTtl(Duration.ofMinutes(5))`.
Shorter, but key names and TTLs hide in configuration; write the manual version first.

### 4.2 Evict after the commit

```java
long newBalance = tx.execute(status -> applyDeposit(accountId, amount));   // commit first
redis.delete("balance:" + accountId);                                     // then evict
```

Evicting before the commit lets a concurrent reader put the *old* value back into the cache. With
`@Transactional`, use `TransactionSynchronization.afterCommit` or `@TransactionalEventListener`.

### 4.3 Fixed-window rate limiter

```java
Long count = redis.opsForValue().increment("ratelimit:" + clientId);   // atomic, creates the key at 1
if (count == 1) redis.expire("ratelimit:" + clientId, Duration.ofSeconds(60));   // window starts now
if (count > 20) {
    Long ttl = redis.getExpire("ratelimit:" + clientId);
    response.setStatus(429);
    response.setHeader("Retry-After", String.valueOf(Math.max(1, ttl)));
    return;
}
```

If the app dies between `INCR` and `EXPIRE`, the key never expires and the client is blocked
forever. Production code does both in one Lua script or a `MULTI`/`EXEC` transaction.

### 4.4 Idempotency key with `SET NX`

```java
Boolean claimed = redis.opsForValue().setIfAbsent("idem:" + key, "PENDING|" + fingerprint, Duration.ofHours(24));
if (Boolean.FALSE.equals(claimed)) {
    String[] stored = redis.opsForValue().get("idem:" + key).split("\\|", 3);
    if (!stored[1].equals(fingerprint)) return status(422);          // same key, other request
    if (stored[0].equals("PENDING")) return status(409);              // first one still running
    return status(201).header("Idempotent-Replayed", "true").body(stored[2]);
}
```

`GET` then `SET` would let two parallel requests both see "absent" and both deposit. `SET NX` is one
atomic command: exactly one wins.

## 5. Common mistakes

- **No TTL** on cache or idempotency keys: Redis fills up, then (with `noeviction`) refuses writes.
- **Caching in the app's memory** (a `HashMap`) with three instances: three different answers.
- **Evicting before the commit**, or updating the cache instead of deleting it: stale balances.
- **Caching misses forever**: a new account shows "not found" until the TTL ends.
- **One Redis with `allkeys-lru` for both cache and idempotency keys**: under memory pressure Redis
  evicts an idempotency key and a retried payment is executed twice. Use `noeviction`, or separate
  instances (a cache Redis and a "state" Redis with persistence).
- **Treating a balance cache as the truth** for a debit decision. Read the database for decisions.
- **Rate limiting by IP only** behind a load balancer: every customer shares one IP.
- **`KEYS *` in production**: it blocks Redis. Use `SCAN`.

## 6. Interview questions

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

## 7. Further reading (in this order)

1. Redis documentation, data types and commands: https://redis.io/docs/latest/develop/data-types/ and https://redis.io/docs/latest/commands/set/
2. Spring Data Redis reference: https://docs.spring.io/spring-data/redis/reference/
3. Spring Boot reference, "Caching": https://docs.spring.io/spring-boot/reference/io/caching.html
4. Redis, key eviction policies: https://redis.io/docs/latest/develop/reference/eviction/
5. IETF draft "The Idempotency-Key HTTP Header Field": https://datatracker.ietf.org/doc/draft-ietf-httpapi-idempotency-key-header/
6. Stripe API, "Idempotent requests": https://docs.stripe.com/api/idempotent_requests
7. Bucket4j documentation: https://bucket4j.com/
