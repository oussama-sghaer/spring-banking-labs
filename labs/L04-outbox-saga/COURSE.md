# L04 — Transactional outbox and sagas: course

> Start here. About 3 h 30 in total, with several power cuts. You need [L03](../L03-kafka/COURSE.md) (Kafka) and
> `@RestController` from [L02](../L02-api-first-security/COURSE.md). Docker Desktop must be running.

## The story

Alexandre sends 50 euros to Céline. His account and hers belong to a service with its own database. Your transfer
service has another one. So there is no single transaction that covers everything, and between any two steps the
power can go off. Still, at the end the money must be in exactly one place.

Two ideas make this possible. The **outbox**: never change your data and send a message separately. The **saga**:
if you cannot undo something, do something new that puts it right.

You learn both in a café that sells birthday parties, where the worst case is a cake too many. Then you build the
bank's version alone.

## The chapters

| # | Chapter | After it you can | Time |
|---|---|---|---|
| 1 | [Two systems, one crash](course/01-two-systems-one-crash.md) | Explain transactions, and why "save and send" is broken | 45 min |
| 2 | [The outbox](course/02-the-outbox.md) | Store a message in the same transaction as the data | 30 min |
| | *Do steps 1 to 3 of [EXERCISE.md](EXERCISE.md)* | | |
| 3 | [The relay](course/03-the-relay.md) | Publish safely, also with two copies of the app | 45 min |
| | *Do step 4* | | |
| 4 | [How to undo a cake](course/04-how-to-undo-a-cake.md) | Design a saga on paper, with its compensations | 30 min |
| 5 | [Play the bakery](course/05-play-the-bakery.md) | Build an orchestrator that survives difficult partners | 60 min |
| | *Do steps 5 and 6 and the measurements* | | |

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
| The rows stay in the outbox, and no error | Chapter 3, section 3.1 (`@EnableScheduling`) |
| The crash check finds a transfer or a command | Chapter 1, section 1.2, and chapter 2, section 2.3 |
| `@Transactional` seems to do nothing | Chapter 1, section 1.2 |
| Two CREDIT commands after a repeated answer | Chapter 5, section 5.2 |
| A transfer never leaves its state | Chapter 5, sections 5.4 and 5.6 |

## Interview questions

1. **What is the dual-write problem?** Updating a DB and a broker separately; any crash in between leaves them inconsistent.
2. **How does the outbox pattern solve it?** Message stored in the same transaction; a relay publishes later; at-least-once.
3. **Polling publisher vs CDC (Debezium)?** Polling: simple, adds DB load and latency. CDC: reads the WAL, near real time, one more system to run.
4. **Why not two-phase commit?** Blocking, needs XA support in every participant, poor availability; Kafka does not take part in XA.
5. **Orchestration vs choreography?** Central control and visible state vs loose coupling and harder tracing. Orchestration for money flows.
6. **What makes a good compensation?** It is a new business action, idempotent, and always possible (a refund, a cancellation), never a delete.
7. **What if a compensation fails?** Retry with backoff, then a terminal state and human handling; record it for audit.
8. **How do you avoid two relays publishing the same row?** `FOR UPDATE SKIP LOCKED`, or one leader instance.
9. **How do you trace one saga across services?** A correlation id (the transferId as key and header), logged and traced.
10. **What is the pivot step of a transfer?** The successful credit: after it, the saga can only complete.

## Further reading (in this order)

1. Chris Richardson, "Pattern: Transactional outbox": https://microservices.io/patterns/data/transactional-outbox.html
2. Chris Richardson, "Pattern: Saga": https://microservices.io/patterns/data/saga.html
3. Hector Garcia-Molina and Kenneth Salem, "Sagas" (1987), the original paper (ACM SIGMOD).
4. Debezium documentation, "Outbox Event Router": https://debezium.io/documentation/reference/transformations/outbox-event-router.html
