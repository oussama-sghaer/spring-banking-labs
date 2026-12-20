# L03 — Kafka for payments: course

> Start here. About 4 hours in total, with a lot of typing and one power cut. You need basic Java and
> [L01, chapters 1 and 2](../L01-ci-quality/COURSE.md) (beans and injection). Docker Desktop must be running.

## The story

A bank receives payments from cards, transfers and phones. The ledger, the fraud check and the notifications
all want to know about each one. If the payment API called them one after the other, the slowest would decide
the speed, and the weakest would decide whether you can pay at all.

So the payment is written down once, in Kafka, and everybody reads it at their own speed. Sending a message is
easy. The rest of the lab is about the two things that can go wrong: a message that nobody can read, and a
message that comes **twice**.

You learn all of it first in a café, where a mistake costs a stamp. Then you build the bank's version alone.

## The chapters

| # | Chapter | After it you can | Time |
|---|---|---|---|
| 1 | [Why events?](course/01-why-events.md) | Say when an event is better than a call, and what it costs | 25 min |
| 2 | [Kafka with your bare hands](course/02-kafka-by-hand.md) | Explain partitions, keys, offsets, groups and lag, because you saw them | 40 min |
| 3 | [The till and the loyalty card, in Spring](course/03-producer-and-listener.md) | Write a producer and a listener | 45 min |
| | *Do steps 1 to 3 of [EXERCISE.md](EXERCISE.md)* | | |
| 4 | [Messages that hurt](course/04-messages-that-hurt.md) | Choose between a retry, a dead-letter topic and a refusal | 45 min |
| | *Do steps 4 and 5* | | |
| 5 | [The order that came twice](course/05-the-order-that-came-twice.md) | Make a consumer idempotent, and explain why you must | 45 min |
| | *Do step 6* | | |
| 6 | [More hands, and tests you can trust](course/06-more-hands-and-tests.md) | Scale a group, read its lag, test with a real broker | 40 min |
| | *Do step 7 and the measurements* | | |

You can also finish all the chapters first, and then do the whole exercise.

## How to use it

- **Type the café code**, do not copy it. Your fingers remember things your eyes skip.
- **Predict first.** Answer every question before you open the hidden part. Kafka will surprise you, and the
  surprise is what you remember.
- **Keep Kafka UI open** on http://localhost:8085.
- **Take the `cafe` package out of `src` before you work on the bank.** Its error handler would also act on
  your bank code.
- The café never shows the bank's solution. Where the bank is different, the chapter tells you *what* is
  different and leaves the *how* to you.

## When you are stuck in the exercise

| Symptom | Go to |
|---|---|
| `/opt/kafka/...` becomes `C:/Program Files/Git/...` | Chapter 2, section 2.1 |
| The app starts, but the listener receives nothing | Chapter 3, section 3.6 |
| You cannot find the import for `JsonMapper` | Chapter 3, section 3.3 |
| The same bad message appears 10 times in the log | Chapter 4, section 4.1 |
| The dead-letter check finds no message | Chapter 4, section 4.4 |
| A payment with amount 0 lands in the dead-letter topic | Chapter 4, section 4.5 |
| A payment is booked twice, or never after an error | Chapter 5, section 5.4 |
| Nothing happens for 45 seconds after a crash | Chapter 6, section 6.2 |

## Interview questions

1. **What does Kafka guarantee about ordering?** Only within a partition. Use a key so related events share a partition.
2. **At-most-once, at-least-once, exactly-once: which do you use for payments?** At-least-once delivery plus idempotent consumers. Kafka transactions give exactly-once only for Kafka-to-Kafka processing, not for a database side effect.
3. **How do you make a consumer idempotent?** Store processed event ids with a unique constraint in the same transaction as the effect; skip if already present.
4. **What is a consumer group and how do you scale consumers?** Consumers sharing a group id split the partitions; max useful consumers = number of partitions.
5. **What is a dead-letter topic? What goes there and what does not?** Messages that can never be processed (unreadable, schema mismatch). Business rejections get normal events.
6. **What is consumer lag and how do you watch it?** Records produced but not processed yet; `kafka-consumer-groups --describe`, or Micrometer/Prometheus metrics.
7. **What happens during a rebalance?** Partitions are reassigned; uncommitted records are delivered again to the new owner (another reason for idempotency).
8. **Why KRaft?** Kafka 4 removed ZooKeeper: the brokers run their own Raft-based metadata quorum, one system less to operate.
9. **Kafka vs RabbitMQ?** Kafka: durable replayable log, high throughput, ordering per partition, consumers pull. RabbitMQ: broker routes and deletes messages after ack, flexible routing, per-message acks (see L05).
10. **How do you evolve an event schema without breaking consumers?** Add optional fields only, never rename or remove; version the event type; a schema registry enforces compatibility.

## Further reading (in this order)

1. Apache Kafka documentation, "Design" (log, partitions, consumer groups, delivery semantics): https://kafka.apache.org/documentation/#design
2. Spring for Apache Kafka reference, "Receiving messages" and "Handling exceptions": https://docs.spring.io/spring-kafka/reference/
3. Confluent, "Error handling patterns in Kafka": https://www.confluent.io/blog/error-handling-patterns-in-kafka/
4. Kafka KRaft operations: https://kafka.apache.org/documentation/#kraft
