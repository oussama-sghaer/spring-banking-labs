# L11 — CQRS read models (MongoDB, Elasticsearch): exercise

## Goal

Project an event stream into two read models: MongoDB documents for "show me my account and its
statement" and an Elasticsearch index for "find that restaurant payment". Rebuild both from zero at
any time, and make every projection idempotent, because events arrive more than once. On the way, use
the NoSQL features a bank interviewer asks about: a compound index that serves the statement query,
a `$jsonSchema` validator, an aggregation pipeline, explicit Elasticsearch mappings and analyzers.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Ports: app **8088**, MongoDB **27017**, Elasticsearch **9200**, Kibana **5601** (optional profile),
  all bound to 127.0.0.1. The checks start their own MongoDB and Elasticsearch with Testcontainers.
- RAM: MongoDB 512 MB + Elasticsearch 1 GB (heap 512 MB) ≈ 1.5 GB, + Kibana 1 GB if you start it,
  + about 1 GB for the checks' JVM. Stop the LedgerFlow stack first if Docker has less than 6 GB.
- Elasticsearch runs **with security disabled** in compose and in the checks. That is only acceptable
  on your machine; COURSE.md 5 says what production needs.
- Read `COURSE.md` and `assets/README.md`. Docker Desktop must be running.
- Run the checks: `./gradlew :L11-cqrs-read-models:test`. 14 checks fail.

## The contract

**Configuration** the checks set: `spring.mongodb.uri` (database `readmodels`),
`spring.elasticsearch.uris`, `lab.events-file` (absolute path of `events.jsonl`),
`lab.index-mapping` (absolute path of `transactions-index.json`).

**HTTP**

| Request | Response |
|---|---|
| `POST /projections/rebuild` | Drops both read models, creates the index from `lab.index-mapping`, replays `lab.events-file` from the start. 200 `{"eventsApplied": 384}` (duplicates not counted). Returns when the data is searchable |
| `POST /projections/events`, `Content-Type: application/x-ndjson`, one event per line | Applies the events that were not applied before. 200 `{"eventsApplied": n}` (0 for a pure replay). Returns when the data is searchable |
| `GET /api/v1/accounts/{accountId}/monthly-summary` | 200 JSON array, oldest month first: `[{"month":"2026-01","inMinor":583169,"outMinor":58358,"count":9}, …]` (money in, money out as a positive number, number of lines; reversed lines excluded; month of `bookedAt` in UTC); 404 for an account without a view. Computed by a MongoDB **aggregation pipeline**, not in Java |
| `GET /api/v1/transactions/search?q=…&accountId=…&size=…` | 200 `{"total": n, "hits": [{"lineId","paymentId","accountId","amountMinor","description","counterpartyName","bookedAt"}]}`; rules in `assets/README.md` |

**MongoDB collections the checks read** (database `readmodels`)

| Collection | Fields |
|---|---|
| `account_view` | `_id` = accountId, `customerId`, `iban`, `balanceMinor` (number), `transactionCount` (number) |
| `statement_line` | `_id` = `<paymentId>:<accountId>`, `accountId`, `amountMinor` (signed), `reversed` (boolean), `bookedAt` (BSON date) |

Anything else (a `processed_event` collection, a checkpoint, more fields) is your choice.

**MongoDB features the checks prove** (`NoSqlCheck`, see COURSE.md 3.3 to 3.5)

| Feature | What the check does |
|---|---|
| Compound index | Runs `find({accountId: "ACC-000048"}).sort({bookedAt: -1}).explain()` on `statement_line`: the winning plan must be an `IXSCAN` with no `COLLSCAN` and no in-memory `SORT` stage |
| Schema validation | Inserts into `account_view` a document with `balanceMinor: "12.50"` and one without `iban`: both must fail with error code 121 (`DocumentValidationFailure`). The rebuild creates the collection with its validator (dropping a collection drops its validator and indexes too) |
| Aggregation | `monthly-summary` for ACC-000048 and ACC-000051 equals `assets/expected-monthly.csv` |

**Elasticsearch**: index `transactions` with the provided mapping, one document per statement line,
document id = line id.

## Steps

1. Dependencies: `spring-boot-starter-data-mongodb` and `spring-boot-starter-data-elasticsearch`
   (or `spring-boot-starter-elasticsearch` for the plain Elasticsearch Java client). Both exist for
   Spring Boot 4.2.0 (checked on Maven Central 2026-12-17). In Spring Boot 4 the MongoDB properties
   are `spring.mongodb.*` (no longer `spring.data.mongodb.*`).
2. Read the stream: one Jackson `JsonNode` (or a sealed interface of records) per line.
3. Idempotency: decide where you remember applied events (`processed_event` with `_id = eventId`
   inserted first, a duplicate-key error = already applied; or a per-account `lastSequence`). Write
   in README.md why you chose it and what happens if the process dies between the two stores.
4. MongoDB projector: `AccountOpened` → insert `account_view`; `PaymentBooked` → one
   `statement_line` per known account + `$inc` on balance and count; `PaymentReversed` → flag the
   lines, `$inc` the opposite amount and −1.
5. MongoDB features: in the rebuild, create `account_view` with a `$jsonSchema` validator
   (`required` fields, `bsonType: ["int", "long"]` for the numbers, `minimum: 0` for the count) and
   the compound index `{accountId: 1, bookedAt: -1}` on `statement_line` (ESR rule: equality field
   first, then the sort field). Store `bookedAt` as a date, not a string. Then the monthly summary:
   `$match` (account, not reversed) → `$group` by `$dateToString: {format: "%Y-%m", date: "$bookedAt"}`
   with `$sum` of `$cond` for in/out and a count → `$sort` → `$project`. Run `.explain("executionStats")`
   in mongosh and copy `totalDocsExamined` before/after the index into README.md.
6. Elasticsearch projector: create the index from the mapping file; index each line with the line id
   as document id; update `reversed` on reversal; refresh before answering.
7. Search: a `bool` query with a `multi_match` (`fields: [description, counterpartyName]`,
   `type: cross_fields`, `operator: and`) in `must`, `term accountId` and `term reversed: false` in
   `filter`.
8. Rebuild: delete both, recreate, replay. Then try it with Kibana Dev Tools (`GET transactions/_search`).

## Done when

- [ ] `./gradlew :L11-cqrs-read-models:test` passes: 14 checks (Projection 4, Search 6 cases + 1, NoSql 3), 0 failures.
- [ ] `README.md` explains in your words: why the read side may lag the write side and what the user
      sees, how you made replays harmless, why a rebuild is the best test of a projection, and why
      Elasticsearch is not the source of truth for a balance; and one paragraph on how you modelled
      the documents (what you embedded, what you referenced, and why a statement is not an array
      inside the account document).
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Rebuild time for 393 events | Log the time around the rebuild; then generate a bigger stream (`generate.py --customers 5000 --months 12` in LedgerFlow, then `make_assets.py` with more accounts) and measure events/s |
| Batching effect | Mongo `bulkWrite` and Elasticsearch `_bulk` vs one call per event: events/s |
| Search latency | `took` in the Elasticsearch response for the six cases, cold and warm |
| Index effect | `totalDocsExamined` and `executionTimeMillis` of the statement query with and without the compound index (`db.statement_line.dropIndex(...)`), from `explain("executionStats")` |
| Write concern cost | Rebuild time with `w: 1` vs `w: "majority"` (single-node replica set: small; write down why it grows on three nodes) |
| Storage | `db.statement_line.stats().size` vs `GET _cat/indices/transactions?v` |

## Stretch goals

- Projection lag: store `occurredAt` of the last event per view and expose "as of" in the API.
- Feed the projector from Kafka (reuse L03) instead of the file, and rebuild by resetting the consumer group offset.
- Aggregations: spend per `description` category per month with an Elasticsearch `terms` + `date_histogram`.
- Fuzzy counterparty search (`fuzziness: AUTO`) and an `asciifolding` analyzer so "Zoe" finds "Zoé" (new index + alias swap without downtime).

- MongoDB transaction: apply the line insert and the `account_view` `$inc` in one multi-document
  transaction (the checks' MongoDB is a single-node replica set, so transactions work); compare with
  the "processed_event first" approach and write down the cost.
- Bucket pattern: a `statement_month` collection with one document per account and month holding the
  lines as an array (capped at 200), and compare reads per statement page.

## How to verify

The checks start red. Expected first failure:
`ProjectionCheck > rebuild_projects_every_account_exactly() FAILED ... [POST /projections/rebuild: {..."status":404...}] expected: 200 but was: 404`
(MongoDB and Elasticsearch start; the app has no endpoints yet).
