# L06 — Redis: cache, rate limiter, idempotency keys: exercise

## Goal

Put Redis in front of an account API three times: as a **cache-aside** store for balances, as a
**rate limiter** shared by every instance, and as the **idempotency-key store** that makes a retried
deposit safe. Then measure what the cache buys you.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Ports: this lab and the LedgerFlow stack share host ports (5432–5434, 6379, 8180, 9092, 5672). Run
  `docker compose down` in the other one first, or `up` fails with "port is already allocated".
- Read `COURSE.md` and its chapters (`course/`), then clean up the café as described there. Docker Desktop must
  be running.
- `docker compose up -d` here starts PostgreSQL on `localhost:5435` and Redis on `localhost:6379`.
- Run the checks: `./gradlew :L06-redis:test`. 11 checks fail. They start their own PostgreSQL and
  Redis with Testcontainers, insert accounts straight into PostgreSQL (as the core banking system
  would) and read Redis directly to see your keys.

## The contract

**HTTP** (every request carries `X-Client-Id`; amounts in EUR cents)

| Call | Answer |
|---|---|
| `GET /api/v1/accounts/{id}/balance` | `200 {"accountId","balanceMinor"}`, `404` if the account does not exist |
| `POST /api/v1/accounts/{id}/deposits` with header `Idempotency-Key` and body `{"amountMinor"}` | `201 {"depositId","balanceMinor"}` |
| same key, same body, again | `201` with the **same** body and header `Idempotent-Replayed: true`; nothing applied twice |
| same key, same body, while the first is still running | `409` (or the replayed `201`) |
| same key, different body | `422` |
| no `Idempotency-Key`, or `amountMinor` ≤ 0 | `400` |
| more than 20 requests from one `X-Client-Id` in its 60 s window | `429` with `Retry-After: <seconds, 1-60>` |

**Redis keys the checks read**

| Key | Value is yours | TTL |
|---|---|---|
| `ratelimit:<clientId>` (anything may follow, e.g. `:<window>`) | the counter | 1-60 s, set when the window opens |
| `balance:<accountId>` | the cached balance | 1-600 s; deleted (or replaced) by every deposit |
| `idem:<Idempotency-Key>` | state + request fingerprint + stored response | 86,000-86,400 s (24 h) |

The window opens at the client's first request (`INCR`, then `EXPIRE` when the counter is 1). Do
not align it on the clock minute: 20 requests that straddle a minute boundary would get through.

**Tables the checks use** (create them with Flyway): `account(id, balance_minor, ...)`, other columns
nullable or with defaults, because the checks insert `(id, balance_minor)` only.

## Steps

1. Add `spring-boot-starter-data-redis`, `spring-boot-starter-jdbc`, `spring-boot-starter-flyway`,
   `org.flywaydb:flyway-database-postgresql`, `runtimeOnly("org.postgresql:postgresql")`.
   Configure `spring.data.redis.host/port` and the datasource for the compose stack.
2. `V1__init.sql`: `account(id varchar primary key, currency char(3) default 'EUR', balance_minor bigint not null)`
   and `deposit(id uuid primary key, account_id, amount_minor, created_at)`.
3. Balance endpoint with cache-aside through `StringRedisTemplate`: read Redis, on a miss read
   PostgreSQL and `SET balance:<id> <value> EX 300`. Do not cache a 404.
   (Optional afterwards: redo it with `@Cacheable`/`@CacheEvict` and `RedisCacheManager`, and compare.)
4. Rate limiter: a `OncePerRequestFilter` (or `HandlerInterceptor`) with `INCR` + `EXPIRE`. Return
   `429` and `Retry-After` = the key's remaining TTL.
5. Deposit with idempotency: `SET idem:<key> PENDING|<fingerprint> NX EX 86400`. If you won, apply the
   deposit in one database transaction, evict `balance:<id>`, then overwrite the key with
   `DONE|<fingerprint>|<response json>` (keep the 24 h TTL). If you lost, compare fingerprints (422),
   answer 409 while `PENDING`, replay the stored response when `DONE`. If the deposit fails, delete
   the key so the client can retry.
6. Run the checks until they pass.

## Done when

- [ ] `./gradlew :L06-redis:test` passes: 11 checks, 0 failures.
- [ ] `README.md` in this folder explains in your words: why the cache is evicted after the
      database commit (and what happens if Redis is down at that moment), why `SET NX` and not
      `GET` then `SET`, and why the idempotency keys must not live in an instance that evicts keys.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Balance latency, cache miss vs hit | 1,000 `GET`s on the 326 accounts of `assets/accounts.csv`: p50/p95 with Redis, then with the cache disabled |
| Hit ratio | `redis-cli INFO stats` → `keyspace_hits / (keyspace_hits + keyspace_misses)` |
| Replay of `assets/deposits.csv` | 100 replays, 900 deposits, total balance 813,303,019 (see `assets/README.md`) |
| Memory per idempotency key | `redis-cli MEMORY USAGE idem:<key>` × keys per day |
| Rate limiter | `for i in $(seq 25); do curl -s -o /dev/null -w "%{http_code} " -H "X-Client-Id: me" localhost:8080/api/v1/accounts/ACC-000001/balance; done` → 20 × 200, then 429 |

## Stretch goals

- Sliding-window limiter with a sorted set (`ZADD`/`ZREMRANGEBYSCORE`/`ZCARD`) in one Lua script.
- Token bucket with Bucket4j and its Redis (Lettuce) proxy manager; compare with your fixed window.
- Stampede protection: when 100 requests miss the same key at once, only one reads PostgreSQL.
- Redis down: make the balance endpoint fall back to PostgreSQL and the limiter fail open; decide (and write down) what the deposit endpoint must do.

## How to verify

The checks start red. Expected first failure:
`RateLimiterCheck > request_21_of_a_client_is_rejected_with_429_and_retry_after() FAILED ... PSQLException: ERROR: relation "account" does not exist`
(no Flyway migration yet). After step 2 they fail on `404`.
