# L11 — CQRS read models (MongoDB, Elasticsearch): course

> Read this before EXERCISE.md. Time: about 5 hours of reading and trying the examples (sections 3.1 to 3.8
> are the NoSQL part: read them even if CQRS is familiar).
> Tools: Spring Boot 4.2 (Spring Data MongoDB 5, Spring Data Elasticsearch 6), MongoDB 8.0,
> Elasticsearch 9.5, Kibana 9.5 (optional).

## 1. Why it exists

A ledger is built for writing: every posting is a balanced, immutable journal entry in PostgreSQL,
checked inside one transaction. Customers and agents, however, ask read questions the journal is
bad at: "show my last 50 transactions with the merchant name", "find every payment to 'Morel' last
quarter", "what is my balance right now", thousands of times per second, from a portal and a mobile
app. Answering them from the journal means joins and sums on the hottest table of the bank.

**CQRS** (Command Query Responsibility Segregation) splits the two: the write side (commands,
ledger-service) stays strict and normalised; one or more **read models** are built from the events
the write side publishes, each shaped for one kind of question. MongoDB stores ready-to-show
documents ("account view", "statement line"); Elasticsearch stores the same lines in an inverted
index for full-text search. If a read model breaks, you drop it and **rebuild** it from the events.

This is how LedgerFlow's `ledger-query` (milestone M08) works, and what "CQRS, event sourcing,
MongoDB, Elasticsearch" on a banking job posting means.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Command / query | A request that changes state / one that only reads it |
| Write model | The model that enforces the rules (ledger journal); the source of truth |
| Read model (view, projection) | A copy of the data shaped for one query, built from events; disposable |
| Projector | The code that applies events to a read model |
| Event sourcing | Storing the events themselves as the source of truth and deriving state from them |
| Rebuild (replay) | Deleting a read model and applying every event again from the start |
| Eventual consistency | The read side reflects a write a little later (milliseconds to seconds) |
| Idempotent projection | Applying the same event twice gives the same result as once |
| At-least-once delivery | The broker may deliver an event more than once; never less |
| Checkpoint | The position (offset, sequence) up to which a projector has applied events |
| Document (MongoDB) | A BSON object in a collection, `_id` is its primary key |
| `$inc` / upsert | Atomic in-place increment / insert-if-missing update |
| Inverted index | Elasticsearch's term → documents map that makes full-text search fast |
| Analyzer | Tokenizer + filters that turn text into terms (`standard`: lower case, split on word boundaries) |
| Mapping | The schema of an index: field types (`keyword` exact, `text` analysed, `long`, `date`) |
| Refresh | Makes recently indexed documents searchable (default every 1 s) |
| Alias | A name pointing to one or more indices, used to swap a rebuilt index in without downtime |
| Embed / reference | Store related data inside the document / store only the other document's `_id` |
| Denormalisation | Copying data into several documents so a read needs no join; normal in read models |
| Compound index | One index over several fields; serves queries on a **prefix** of those fields |
| ESR rule | Compound index field order: Equality, then Sort, then Range |
| `explain()` | Shows the plan MongoDB chose: `IXSCAN` (index), `COLLSCAN` (full scan), `SORT` (in memory) |
| Aggregation pipeline | A list of stages (`$match`, `$group`, `$project`, `$sort` …) run inside MongoDB |
| `$jsonSchema` validator | Collection rule that rejects documents of the wrong shape (error 121) |
| Replica set | A primary and secondaries holding the same data; needed for failover and transactions |
| Write concern / read concern | How many nodes must have a write before it counts / which data a read may see |
| BM25 | Elasticsearch's relevance formula: term frequency, inverse document frequency, field length |
| Shard / replica (Elasticsearch) | A piece of an index / a copy of a piece |
| CAP / PACELC | Under a partition choose consistency or availability / else choose latency or consistency |

## 3. How it works

```mermaid
flowchart LR
    W[ledger-service<br/>write model, PostgreSQL] -->|PaymentBooked, PaymentReversed| S[(event stream<br/>Kafka in M08, events.jsonl here)]
    S --> P{projector<br/>seen eventId?}
    P -->|no| M[(MongoDB<br/>account_view, statement_line)]
    P -->|no| E[(Elasticsearch<br/>index transactions)]
    P -->|yes| X[skip]
    M --> Q1[GET account / statement]
    E --> Q2[GET search?q=]
```

For each event, in order:

1. Has this `eventId` been applied? If yes, skip it (duplicates, replays).
2. `AccountOpened`: create the account view with balance 0.
3. `PaymentBooked`: for each side that is one of our accounts, add a statement line (signed
   amount) and increment balance and count; index the line in Elasticsearch.
4. `PaymentReversed`: flag the payment's lines `reversed`, subtract them from balance and count,
   update the indexed documents.
5. Remember the event as applied (and the checkpoint).

**Rebuild**: delete everything, recreate the index from the mapping, apply the whole stream. If the
result differs from the incremental result, a projector has a bug. That is why the checks rebuild.

Two stores and no distributed transaction: if the app dies after the MongoDB write and before the
Elasticsearch write, the event must be applied again on restart, so **every write must be
idempotent on its own** (`_id` = line id in both stores, `$inc` guarded by "line inserted for the
first time").

### 3.1 NoSQL families: pick by the question, not by fashion

"NoSQL" is four or five different tools. A bank usually runs several next to its relational core:

| Family | Example | Data shape | Banking use | Weak at |
|---|---|---|---|---|
| Key-value | Redis (L06) | key → value, in memory | sessions, rate limits, idempotency keys, cache | queries by anything but the key; durability by default |
| Document | MongoDB (this lab) | JSON-like documents, nested | customer profiles, read models, product catalogues, onboarding files | multi-entity invariants (double entry), ad-hoc joins |
| Search engine | Elasticsearch (this lab) | inverted index over documents | transaction search, AML screening by name, log analytics | being a source of truth; strong consistency; updates in place |
| Wide-column | Cassandra, HBase | rows by partition key, columns per row | very high write rates (card events, IoT), time series | anything not designed into the partition key; no joins, limited transactions |
| Graph | Neo4j | nodes and relationships | fraud rings, beneficial-ownership chains | bulk aggregates over everything |

The ledger itself stays relational: double entry needs "debit and credit commit together or not at
all", constraints, and SQL reporting. NoSQL stores sit **around** it, fed by its events.

### 3.2 MongoDB document modelling: embed or reference

MongoDB has no joins at write time and an expensive `$lookup` at read time, so you model **for the
query**: one read per screen where you can. The question for each relationship is "embed or
reference?".

| Embed (sub-document or array inside the parent) when | Reference (store the other `_id`) when |
|---|---|
| The child is read together with the parent almost every time | The child is read on its own or by many parents |
| The child is owned by one parent ("contains") | The relationship is many-to-many |
| The array is **bounded** and small (a customer's 1–5 addresses) | The array grows without limit (an account's transactions) |
| Child and parent change together (one atomic document write) | The child changes often and independently |

Two hard limits drive the answer for a ledger: a document is at most **16 MB**, and every update
rewrites the document. An account with all its transactions in an array grows forever, gets slower
to update, and finally fails. So in this lab:

- `account_view` is one small document per account (balance, count): the "account header" screen.
- `statement_line` is one document per line with `accountId` as a reference: the statement is a
  query (`find({accountId}).sort({bookedAt: -1}).limit(50)`), served by an index.
- The customer's name and IBAN are **copied** (denormalised) into the view: duplication is normal in
  a read model, because the events will update every copy.

Patterns worth knowing by name (MongoDB calls them "schema design patterns"): **computed** (store the
balance instead of summing on each read), **bucket** (one document per account per month with up to
N lines: fewer, bigger documents), **subset** (embed the last 10 lines in the account view, keep the
rest in `statement_line`), **extended reference** (copy the few fields of the referenced document you
always show), **schema versioning** (a `schemaVersion` field so old and new shapes live together).

### 3.3 Indexes: single, compound, the ESR rule, explain

Without an index, MongoDB reads every document of the collection (`COLLSCAN`). An index is a B-tree
over one or more fields, kept in step with every write (so each index costs write time and RAM).

- **Single-field**: `{accountId: 1}`. `_id` always has a unique index.
- **Compound**: `{accountId: 1, bookedAt: -1}`. Order matters: it serves queries on `accountId`, and
  on `accountId` + sort by `bookedAt`, but not a query on `bookedAt` alone (prefix rule).
- **ESR rule** for the field order: **E**quality fields first (`accountId`), then **S**ort fields
  (`bookedAt`), then **R**ange fields (`amountMinor > 10000`). Then the index returns documents
  already in order and MongoDB skips the in-memory `SORT` stage (which has a 100 MB memory limit).
- **Unique**, **partial** (`partialFilterExpression: {reversed: false}`: index only live lines),
  **TTL** (expire documents after N seconds: idempotency keys, sessions), **multikey** (on an array
  field: one index entry per element), **text** and **wildcard** indexes.
- **Covered query**: every field the query needs is in the index, so MongoDB never reads the
  documents (`totalDocsExamined: 0`).

Read the plan, do not guess it:

```javascript
db.statement_line.find({accountId: "ACC-000048"}).sort({bookedAt: -1}).explain("executionStats")
// queryPlanner.winningPlan: IXSCAN { accountId: 1, bookedAt: -1 } -> FETCH        good
//                           COLLSCAN -> SORT                                     no index, in-memory sort
// executionStats: nReturned 25, totalKeysExamined 25, totalDocsExamined 25        ideal: all three equal
```

### 3.4 The aggregation pipeline

An aggregation is a list of **stages**; each stage takes documents in and passes documents on, like a
Java `Stream`. It runs inside the database, next to the data and its indexes.

| Stage | Like | Note |
|---|---|---|
| `$match` | `WHERE` | Put it first: it can use an index |
| `$group` | `GROUP BY` + `SUM/COUNT` | `_id` is the group key; accumulators `$sum`, `$avg`, `$min`, `$max`, `$push` |
| `$project` / `$set` | `SELECT` expressions | Rename, compute, drop fields |
| `$sort`, `$limit`, `$skip` | `ORDER BY`, `LIMIT`, `OFFSET` | `$sort` + `$limit` together keep only the top N in memory |
| `$lookup` | `LEFT JOIN` | Slow on big collections; a hint your model may be wrong |
| `$unwind` | Explode an array into one document per element | |
| `$facet`, `$bucket` | Several aggregations at once, histograms | |
| `$merge` / `$out` | `INSERT ... SELECT` | Write the result into a collection (a materialised view) |

The monthly summary of this lab (see 4.7 for the Java version):

```javascript
db.statement_line.aggregate([
  { $match: { accountId: "ACC-000048", reversed: false } },                // uses the compound index
  { $group: {
      _id: { $dateToString: { format: "%Y-%m", date: "$bookedAt" } },     // needs bookedAt as a date
      inMinor:  { $sum: { $cond: [ { $gt: ["$amountMinor", 0] }, "$amountMinor", 0 ] } },
      outMinor: { $sum: { $cond: [ { $lt: ["$amountMinor", 0] }, { $multiply: ["$amountMinor", -1] }, 0 ] } },
      count:    { $sum: 1 } } },
  { $sort: { _id: 1 } },
  { $project: { _id: 0, month: "$_id", inMinor: 1, outMinor: 1, count: 1 } }
])
```

### 3.5 Schema validation: "schemaless" is a choice, not a default

MongoDB accepts any document unless you tell it otherwise. In a bank, a balance stored once as a
string ("12.50") breaks every `$sum` that follows, silently. A **validator** makes the database refuse
such writes (error 121, `DocumentValidationFailure`):

```javascript
db.createCollection("account_view", { validator: { $jsonSchema: {
  bsonType: "object",
  required: ["customerId", "iban", "balanceMinor", "transactionCount"],
  properties: {
    customerId:       { bsonType: "string", pattern: "^CUS-[0-9]{5}$" },
    iban:             { bsonType: "string" },
    balanceMinor:     { bsonType: ["int", "long"] },          // never double for money
    transactionCount: { bsonType: ["int", "long"], minimum: 0 }
  } } },
  validationLevel: "strict", validationAction: "error" })      // "warn" only logs: useful during a migration
```

The validator belongs to the collection: dropping the collection drops it (and its indexes), so a
rebuild must create both again. Application-side validation (Bean Validation on your records) is still
useful, but only the database sees writes from every client (scripts, other services, mongosh).

### 3.6 Transactions, write concern, read concern

- **Single-document writes are atomic** in MongoDB: `$inc` on `balanceMinor` and `transactionCount`
  of one view in one `updateOne` can never be half applied. Good modelling makes most writes single-document.
- **Multi-document transactions** (since 4.0) need a **replica set** (the Testcontainers MongoDB is a
  single-node replica set, so they work in the checks). They cost latency and locks: use them for
  the rare write that must touch two documents together, not by default.
- **Write concern** says when a write counts as done: `w: 1` (the primary has it), `w: "majority"`
  (most replica-set members have it: survives a primary failover; the default since 5.0),
  `j: true` (written to the on-disk journal). For anything with money in it, `majority`.
- **Read concern** says what a read may see: `local` (latest on this node, may be rolled back),
  `majority` (only data acknowledged by a majority), `linearizable` (strongest, slowest).
  **Read preference** says which node: `primary` (read-your-writes) or `secondary` (scales reads, may be stale).
- Spring: `@Transactional` with a `MongoTransactionManager` bean; write concern via
  `MongoTemplate.setWriteConcern(WriteConcern.MAJORITY)` or the connection string (`?w=majority`).

### 3.7 Elasticsearch: inverted index, mappings, analyzers, relevance

- **Inverted index**: for each term, the list of documents that contain it. Searching "rent" is a
  lookup of one term, not a scan of every description.
- **Analysis** happens at index time and again at query time, with the **same analyzer**: a
  **character filter** (strip HTML), a **tokenizer** (`standard`: split on word boundaries), then
  **token filters** (`lowercase`, `asciifolding` so "Zoé" = "zoe", `stop`, `stemmer` so "payments" =
  "payment", `synonym`). "Salary 02/2026" becomes `salary`, `02`, `2026`. Try it with `_analyze` (4.5).
- **Mapping** = the schema: `text` (analysed, for full text), `keyword` (exact: ids, IBANs, filters,
  sorting, aggregations), `long`, `scaled_float`, `date`, `boolean`. One field can have both via
  **multi-fields** (`counterpartyName` + `counterpartyName.raw`). **Dynamic mapping** guesses types
  from the first document it sees: an account id becomes `text` and exact filters stop working. This
  lab uses `dynamic: strict`: unknown fields are rejected. A field's type cannot be changed in place:
  create a new index and **reindex**, then move an **alias**.
- **Relevance**: queries in `must`/`should` are scored with **BM25**: a term counts more when it is
  frequent in the document (term frequency, with saturation), rare across the index (inverse document
  frequency), and in a short field. `filter` clauses do not score and are cached. `match` analyses the
  query text, `term` does not (never use `term` on a `text` field).
- **Near real time**: a document becomes searchable after a **refresh** (default every second), not at
  index time. **Shards** split an index for scale (fixed at creation), **replicas** copy shards for
  availability and read throughput. There is no multi-document transaction: Elasticsearch is a copy,
  rebuilt from the truth, never the truth.

### 3.8 SQL or NoSQL? CAP, PACELC and banking constraints

**CAP**: when the network splits nodes (Partition), a distributed store chooses Consistency (refuse
some requests) or Availability (answer, maybe with stale data). **PACELC** adds the everyday case:
Else, even without a partition, it trades Latency against Consistency. A MongoDB replica set with
majority writes and primary reads leans CP; Cassandra with consistency level ONE leans AP;
Elasticsearch is near-real-time (stale for up to a second) by design.

| Question | Relational (PostgreSQL, Oracle) | Document (MongoDB) | Search (Elasticsearch) |
|---|---|---|---|
| Money must balance across rows | Yes: ACID transactions, constraints, triggers | Possible (transactions) but not its strength | No |
| Data shape | Stable, many relationships | Nested, varies per record, read as a whole | Text to search, logs |
| Queries | Ad hoc, joins, reporting | Known in advance, by key or index | Full text, fuzzy, relevance, aggregations on large sets |
| Scale-out | Mostly vertical, read replicas, partitioning | Built-in sharding by a shard key | Built-in sharding |
| Regulator asks "prove this balance" | The journal is the proof | A copy | A copy |

Banking rule of thumb: **the system of record is relational and event-driven; NoSQL stores are read
models, caches and search indexes built from its events**, each one rebuildable. Pick NoSQL for a
reason you can state (a query shape, a scale need, a document that really is a document), and keep
regulatory constraints in mind: data residency (where the shards live), retention and the right to
erasure (deleting a customer from every copy), encryption at rest and field-level encryption for PII.

## 4. Annotated examples

### 4.1 Remember applied events with a unique key

```java
try {
    mongo.insert(new ProcessedEvent(event.eventId(), Instant.now()), "processed_event");   // _id = eventId
} catch (DuplicateKeyException alreadyApplied) {
    return false;                                       // seen before: skip, do not count it
}
```

Insert first, then apply: if applying fails, delete the marker (or keep the marker in the same
document write, see 4.2). Discuss the failure window in README.md.

### 4.2 Idempotent per-document update

```java
// Insert the line only if it is new; increment the balance only when the insert happened.
UpdateResult r = mongo.upsert(query(where("_id").is(lineId)),
        new Update().setOnInsert("accountId", accountId).setOnInsert("amountMinor", amount)
                    .setOnInsert("reversed", false).setOnInsert("bookedAt", Date.from(bookedAt)), "statement_line");
if (r.getUpsertedId() != null) {
    mongo.updateFirst(query(where("_id").is(accountId)),
            new Update().inc("balanceMinor", amount).inc("transactionCount", 1), "account_view");
}
```

### 4.3 Create the index from the provided mapping

```java
client.indices().delete(d -> d.index("transactions").ignoreUnavailable(true));
client.indices().create(c -> c.index("transactions").withJson(Files.newInputStream(mappingFile)));
```

With Spring Data Elasticsearch, `ElasticsearchOperations.indexOps(IndexCoordinates.of("transactions"))`
gives `delete()`, `create(settings, mapping)`, `refresh()`.

### 4.4 Index a line, then search

```java
client.index(i -> i.index("transactions").id(line.lineId()).document(line));   // same id = overwrite, not duplicate
client.indices().refresh(r -> r.index("transactions"));                         // searchable now

client.search(s -> s.index("transactions").size(size).query(q -> q.bool(b -> b
        .must(m -> m.multiMatch(mm -> mm.query(text).fields("description", "counterpartyName")
                .type(TextQueryType.CrossFields).operator(Operator.And)))
        .filter(f -> f.term(t -> t.field("reversed").value(false)))
        .filter(f -> f.term(t -> t.field("accountId").value(accountId))))), LineDocument.class);
```

`must` scores, `filter` only includes/excludes (cached, no scoring): put exact conditions in `filter`.

### 4.5 Collection with a validator, and the compound index (in the rebuild)

```java
mongo.dropCollection("account_view");                     // drops its validator and indexes too
mongo.createCollection("account_view", CollectionOptions.empty().validator(Validator.document(Document.parse("""
        {$jsonSchema: {bsonType: "object", required: ["customerId", "iban", "balanceMinor", "transactionCount"],
          properties: {balanceMinor: {bsonType: ["int", "long"]}, transactionCount: {bsonType: ["int", "long"], minimum: 0}}}}
        """))));
mongo.indexOps("statement_line").createIndex(new Index()
        .on("accountId", Sort.Direction.ASC)                // E: equality
        .on("bookedAt", Sort.Direction.DESC));              // S: sort
```

`Validator.schema(MongoJsonSchema.builder()...)` builds the same schema in Java; `@Document` +
`@CompoundIndex` on a mapped class creates the index too, but only with
`spring.data.mongodb.auto-index-creation=true`, which is off by default (and should be, in production:
index builds belong in a migration, not in application start-up).

### 4.6 The monthly summary with Spring Data's aggregation API

```java
Aggregation monthly = newAggregation(
        match(where("accountId").is(accountId).and("reversed").is(false)),
        project("amountMinor")
                .and(DateOperators.dateOf("bookedAt").toString("%Y-%m")).as("month")
                .and(ConditionalOperators.when(where("amountMinor").gt(0)).thenValueOf("amountMinor").otherwise(0)).as("in")
                .and(ConditionalOperators.when(where("amountMinor").lt(0))
                        .thenValueOf(ArithmeticOperators.valueOf("amountMinor").multiplyBy(-1)).otherwise(0)).as("out"),
        group("month").sum("in").as("inMinor").sum("out").as("outMinor").count().as("count"),
        sort(Sort.Direction.ASC, "_id"),
        project("inMinor", "outMinor", "count").and("_id").as("month").andExclude("_id"));
List<Month> months = mongo.aggregate(monthly, "statement_line", Month.class).getMappedResults();
// record Month(String month, long inMinor, long outMinor, int count) {}
```

Log `monthly.toString()`: it prints the pipeline as JSON, ready to paste into mongosh with `.explain()`.

### 4.7 Look at it by hand

```bash
docker compose exec mongodb mongosh readmodels --eval 'db.account_view.find({_id:"ACC-000048"})'
docker compose exec mongodb mongosh readmodels --eval 'db.statement_line.find({accountId:"ACC-000048"}).sort({bookedAt:-1}).explain("executionStats").executionStats'
docker compose exec mongodb mongosh readmodels --eval 'db.getCollectionInfos({name:"account_view"})[0].options.validator'
curl -s 'localhost:9200/transactions/_search?q=description:rent&pretty'
curl -s 'localhost:9200/transactions/_search?pretty' -H 'Content-Type: application/json' -d '{"explain":true,"size":1,"query":{"match":{"description":"loan repayment"}}}'   # BM25 details
curl -s 'localhost:9200/transactions/_analyze' -H 'Content-Type: application/json' -d '{"analyzer":"standard","text":"Salary 02/2026"}'
```

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| Projection not idempotent (`$inc` on every delivery) | Balances drift by the amount of every redelivered event | Remember applied events, or make every write conditional on "first time" |
| Treating the read model as the truth (paying from the Mongo balance) | A lagging or broken view authorises money that is not there | Decisions on the write side only; views are for display |
| No rebuild path | A projector bug corrupts the view forever | Keep the events, make rebuild a single command, test it |
| Dynamic mapping in Elasticsearch | `accountId` becomes `text`, exact filters miss; a typo creates a new field | Explicit mapping, `dynamic: strict` |
| Searching right after indexing without refresh | Tests flake: the document is not visible for up to 1 s | `refresh` (or `refresh=wait_for`) where read-your-writes matters; never on every write in production |
| Money as `float`/`double` | Rounding errors in sums | `long` minor units |
| One huge collection without the query's key as `_id`/index | Collection scans per request | Design documents per query; index `accountId` + `bookedAt` |
| Elasticsearch with security disabled outside your laptop | Anyone on the network reads every transaction | TLS + authentication (default since 8.0), API keys per service, network policy |
| Rebuilding into the live index | Search is empty or half full during the rebuild | Build `transactions-v2`, then switch the alias atomically |
| Unbounded array in a document (all transactions inside the account) | Documents grow to the 16 MB limit; every update rewrites a huge document | One document per line (or the bucket pattern), referenced by `accountId` |
| Compound index in the wrong order (`{bookedAt: 1, accountId: 1}`) | The statement query scans many keys or sorts in memory | ESR: equality fields first, then the sort field; check with `explain()` |
| Dates stored as strings | `$dateToString`, date ranges and TTL indexes do not work; sorting depends on the format | BSON `Date` (`Instant`/`Date` in Java) |
| "Schemaless" in production | One bad writer stores `"12.50"` and every `$sum` is wrong | `$jsonSchema` validator + validation in the code |
| `w: 1` for money-related writes | A write acknowledged by the primary is lost on failover | `w: "majority"` (the default since MongoDB 5.0; do not lower it) |
| `term` query on a `text` field | No hits: the query is not analysed but the field was | `match` on `text`, `term` on `keyword` |
| Ignoring event order per account | A reversal applied before its booking does nothing, then the booking counts | Order by key (account) in Kafka; or park unknown-payment reversals and retry |

## 6. Interview questions

1. **What is CQRS and when is it worth it?** Separate models for writes and reads; worth it when read patterns differ a lot from the write model or must scale separately, not for simple CRUD.
2. **CQRS vs event sourcing?** CQRS splits reads from writes; event sourcing stores events as the truth. They combine well but are independent.
3. **How do you handle eventual consistency in the UI?** Return the command's result directly, show "pending" states, version or "as of" timestamps, read-your-writes via the write model for that user.
4. **How do you make a projection idempotent?** Key every write by a business id (event id, line id), upserts with `setOnInsert`, remember applied event ids or a checkpoint per partition.
5. **How do you rebuild a read model without downtime?** Build a new collection/index from offset 0, catch up, swap an alias or a pointer, delete the old one.
6. **Why MongoDB for views?** Documents match the screen (one read per page), flexible schema per view, easy horizontal scaling; no joins needed at read time.
7. **`text` vs `keyword` in Elasticsearch?** `text` is analysed for full-text search; `keyword` is stored as-is for exact filters, sorting and aggregations.
8. **`must` vs `filter`?** Both must match; `must` affects the score, `filter` does not and is cached.
9. **What happens if the projector crashes between MongoDB and Elasticsearch writes?** The event is re-applied after restart; both writes must be idempotent, so the result is the same.
10. **How would you secure Elasticsearch holding transactions?** TLS, authentication and role-based access (index-level, document-level security per customer), audit logging, encryption at rest, no public exposure.

### More NoSQL questions (asked in banking interviews)

11. **Embed or reference in MongoDB?** Embed what is read with the parent, owned by it and bounded; reference what grows without limit, is shared, or changes on its own. The 16 MB document limit and "every update rewrites the document" decide for transactions: reference.
12. **What is the ESR rule?** Compound index order: equality fields, then sort fields, then range fields, so the index both filters and returns documents in order.
13. **How do you know a MongoDB query uses an index?** `explain("executionStats")`: `IXSCAN` instead of `COLLSCAN`, no `SORT` stage, and `totalDocsExamined` close to `nReturned`.
14. **What does the aggregation pipeline give you over doing it in Java?** The work runs next to the data, uses indexes in the first `$match`, and only the result crosses the network.
15. **Does MongoDB support ACID transactions?** Single-document writes are always atomic; multi-document transactions exist since 4.0 on replica sets, at a latency cost: model so most writes touch one document.
16. **Write concern `majority` vs `1`?** `1` is acknowledged by the primary only and can be rolled back on failover; `majority` survives it. Money-related writes use `majority`.
17. **How does Elasticsearch rank results?** BM25: frequent in the document, rare in the index, short field = higher score; `filter` clauses do not score.
18. **What is an analyzer and why must index and query use the same one?** Character filters, a tokenizer and token filters that turn text into terms; if the query is analysed differently, the terms do not match.
19. **Explain CAP with a banking example.** During a network split, a ledger refuses writes rather than risk a double spend (CP); a "recent transactions" view may show slightly old data rather than fail (AP).
20. **When would you not use NoSQL in a bank?** For the system of record of money: double entry needs multi-row invariants, constraints, ad-hoc reporting and an auditable truth; relational fits. NoSQL serves read models, caches, search and high-volume event data around it.

## 7. Further reading (in this order)

1. Martin Fowler, "CQRS": https://martinfowler.com/bliki/CQRS.html
2. Microsoft Azure Architecture Center, "CQRS pattern" and "Event Sourcing pattern": https://learn.microsoft.com/azure/architecture/patterns/cqrs
3. Spring Data MongoDB reference: https://docs.spring.io/spring-data/mongodb/reference/
4. MongoDB manual, update operators (`$inc`, `$setOnInsert`) and upserts: https://www.mongodb.com/docs/manual/reference/operator/update/
5. Elasticsearch guide, mapping and `bool` query: https://www.elastic.co/docs/manage-data/data-store/mapping and https://www.elastic.co/docs/reference/query-languages/query-dsl/query-dsl-bool-query
6. Elasticsearch Java API client: https://www.elastic.co/docs/reference/elasticsearch/clients/java
7. Spring Data Elasticsearch reference: https://docs.spring.io/spring-data/elasticsearch/reference/
8. Elasticsearch security basics: https://www.elastic.co/docs/deploy-manage/security
9. MongoDB manual, data modelling (embedding vs references, schema design patterns): https://www.mongodb.com/docs/manual/data-modeling/
10. MongoDB manual, indexes and the ESR guideline: https://www.mongodb.com/docs/manual/indexes/ and https://www.mongodb.com/docs/manual/tutorial/equality-sort-range-guideline/
11. MongoDB manual, aggregation pipeline: https://www.mongodb.com/docs/manual/core/aggregation-pipeline/
12. MongoDB manual, schema validation: https://www.mongodb.com/docs/manual/core/schema-validation/
13. MongoDB manual, transactions, write concern and read concern: https://www.mongodb.com/docs/manual/core/transactions/ and https://www.mongodb.com/docs/manual/reference/write-concern/
14. Elasticsearch guide, text analysis and relevance: https://www.elastic.co/docs/manage-data/data-store/text-analysis and https://www.elastic.co/docs/reference/elasticsearch/index-settings/similarity
15. Martin Kleppmann, *Designing Data-Intensive Applications* (O'Reilly), chapters 2 (data models), 3 (storage and indexes), 5 and 9 (replication, consistency): the best single book on SQL vs NoSQL trade-offs.
