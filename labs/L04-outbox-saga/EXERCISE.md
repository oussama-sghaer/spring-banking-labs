# L04 — Transactional outbox and sagas: exercise

## Goal

Build a transfer service that moves money between accounts owned by another service, using an
orchestrated saga with a compensating refund, and publish every command through a transactional
outbox. Then prove it survives crashes and duplicates.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Ports: this lab and the LedgerFlow stack use the same host ports (8180, 9092). Run
  `docker compose down` in the other one first, or `up` fails with "port is already allocated".
- Read `COURSE.md` and its chapters (`course/`), then clean up the café as described there. Finish L03 first
  (you reuse its Kafka knowledge).
- `docker compose up -d` here starts PostgreSQL on `localhost:5433`, Kafka on `localhost:9092` and
  Kafka UI on http://localhost:8085.
- Run the checks: `./gradlew :L04-outbox-saga:test`. 7 checks fail (404). They start their own
  PostgreSQL and Kafka with Testcontainers and play the accounts service.

## The contract

**HTTP**

| Call | Answer |
|---|---|
| `POST /api/v1/transfers` `{"fromAccount","toAccount","amountMinor","currency"}` | `202 {"transferId","state"}`; `400` if `amountMinor` ≤ 0 or a field is missing |
| `GET /api/v1/transfers/{id}` | `200 {"transferId","state"}`, `404` if unknown |
| Header `X-Chaos: fail-after-outbox-insert` on the POST | crash after the outbox insert, before commit → `500` |

**Kafka** (key = `transferId` on both topics)

| Topic | Value |
|---|---|
| `accounts.commands` (you publish) | `{"commandId","transferId","type":"DEBIT"\|"CREDIT"\|"REFUND","accountId","amountMinor","currency"}` |
| `accounts.replies` (you consume) | `{"commandId","transferId","type","status":"OK"\|"FAILED","reason"}` |

**Tables the checks read** (create them with Flyway): `transfer(id, from_account, …, state)` and
`outbox(id, aggregate_id, topic, message_key, payload, created_at, published_at)`, where
`aggregate_id` is the transferId and `published_at` stays null until Kafka acknowledged the record.

## Steps

1. Add `spring-boot-starter-jdbc` (or `-data-jpa`), `spring-boot-starter-flyway`,
   `flyway-database-postgresql`, `postgresql` (runtime), `spring-boot-starter-kafka`,
   `spring-boot-starter-json`. Configure the consumer group `transfer-saga`, `earliest`.
2. `V1__init.sql`: `transfer`, `outbox`, `processed_reply(command_id primary key)`.
3. `POST`: validate, insert the transfer (`STARTED`) and the DEBIT command into the outbox, in one
   `@Transactional` method. `GET` returns the state.
4. The relay: a `@Scheduled` polling publisher with `FOR UPDATE SKIP LOCKED`, waiting for the Kafka
   ack before setting `published_at`. Add `@EnableScheduling`.
5. The orchestrator: a `@KafkaListener` on `accounts.replies` that follows the state diagram in the
   course, writes the next command into the outbox, and ignores replies already processed.
6. Failure injection: the `X-Chaos` header, enabled only when `lab.chaos.enabled=true` (true in the
   default profile of this lab, false in a `prod` profile).

## Done when

- [ ] `./gradlew :L04-outbox-saga:test` passes: 7 checks, 0 failures.
- [ ] `README.md` in this folder explains in your words: the dual-write problem, why the relay gives
      at-least-once, and why REFUND is not a rollback.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

Run the 1,000 transfers in `assets/transfers.csv` against the compose stack. You need someone to
answer the commands: write a small `accounts-simulator` profile (a listener on `accounts.commands`
that replies `FAILED` to a DEBIT above 50,000.00 EUR or a CREDIT to an account starting with
`ACC-CLOSED`, `OK` otherwise). The `expectedState` column tells you the right outcome.

| Metric | How |
|---|---|
| All 1,000 transfers in their expected final state | `select state, count(*) from transfer group by state` → 900 / 50 / 50 |
| Outbox lag: time from insert to publish | `avg(published_at - created_at)` |
| Throughput, transfers completed per second | first/last state change over the run |
| Crash test: kill the app (`Ctrl+C`) in the middle of the run, restart | no transfer stuck in `STARTED`/`DEBITED`/`COMPENSATING` once the run ends; count duplicates the simulator saw |

## Stretch goals

- Replace the polling relay with Debezium's outbox event router (Kafka Connect in compose).
- Add a timeout: a transfer still `DEBITED` after 30 s triggers the REFUND.
- Choreography version: no orchestrator, the accounts service reacts to events. Compare the code.

## How to verify

The checks start red. Expected first failure:
`TransferSagaCheck > accepted_transfer_publishes_a_debit_command_through_the_outbox() FAILED ... status 404`.
