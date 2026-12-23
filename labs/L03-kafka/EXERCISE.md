# L03 — Kafka for payments: exercise

## Goal

Build a Spring Boot consumer that reads payment requests from Kafka and answers each one exactly once:
booked, rejected (business rule), or parked on the dead-letter topic (unreadable). Then replay 10,005
real-looking events and measure it.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Ports: this lab and the LedgerFlow stack use the same host ports (8180, 9092). Run
  `docker compose down` in the other one first, or `up` fails with "port is already allocated".
- Read `COURSE.md` and chapters 1 to 3 (`course/`). Chapter 4 belongs to steps 4 and 5, chapter 5 to step 6,
  chapter 6 to step 7. Take your `cafe` package out of `src` first.
- `docker compose up -d` here starts Kafka on `localhost:9092` and Kafka UI on http://localhost:8085.
- Run the checks: `./gradlew :L03-kafka:test`. 5 checks fail. They start their own Kafka with
  Testcontainers; the compose one is for you to explore and for step 6.

## The contract (topics and messages)

| Topic | Key | Value (JSON) |
|---|---|---|
| `payments.requested` (input) | debit account | `{"paymentId","debitAccount","creditAccount","amountMinor","currency","requestedAt","channel"}` |
| `payments.booked` | debit account | `{"paymentId","debitAccount","creditAccount","amountMinor","currency","bookedAt"}` |
| `payments.rejected` | debit account | `{"paymentId","reason"}` |
| `payments.requested.DLT` | original key | the original value, unchanged |

Rules: `amountMinor` must be > 0, otherwise rejected. The same `paymentId` is answered only once.

## Steps

1. Add `spring-boot-starter-kafka` and `spring-boot-starter-json`; configure the consumer group
   `payments-consumer` and `auto-offset-reset: earliest`.
2. A `@KafkaListener` on `payments.requested` that parses the JSON (Jackson 3, `tools.jackson`).
3. Publish `payments.booked` keyed by the debit account, with `bookedAt` = now.
4. Business rule: amount ≤ 0 → `payments.rejected` with a reason.
5. Errors: a `DefaultErrorHandler` with a `DeadLetterPublishingRecoverer` to
   `payments.requested.DLT`; do not retry unreadable messages.
6. Idempotency: skip a `paymentId` already processed (in memory is fine here; explain the production
   version in your README).
7. Replay the asset file against the compose Kafka (Kafka UI → topic → Produce, or a small producer
   `CommandLineRunner` in a `replay` profile reading `assets/payment-events.jsonl`, key = `debitAccount`).

## Done when

- [ ] `./gradlew :L03-kafka:test` passes: 5 checks, 0 failures.
- [ ] After the replay: `payments.booked` holds 9,775 records, `payments.rejected` 25,
      `payments.requested.DLT` 5, and the 200 duplicates produced nothing.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Time to process the 10,005 events, events/second | log first/last timestamps, or Kafka UI |
| Consumer lag during the replay | `kafka-consumer-groups.sh --describe --group payments-consumer` |
| Same replay with `spring.kafka.listener.concurrency: 3` (topic has 3 partitions in compose) | compare events/second, check per-account order still holds |

## Stretch goals

- Kill the app in the middle of the replay, restart it, and show what is processed twice without
  idempotency (switch it off with a property) and with it.
- Replace the in-memory set with a PostgreSQL `processed_event` table (unique key) via Testcontainers.
- Add Micrometer metrics: booked/rejected/dead-lettered counters.

## How to verify

The checks start red. Expected first failures include:
`PaymentConsumerCheck > valid_payment_is_booked_once_keyed_by_debit_account() FAILED ... [a payments.booked event for PAY-T-…] Expected size: 1 but was: 0`.
