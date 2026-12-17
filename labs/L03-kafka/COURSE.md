# L03 — Kafka for payments: course

> Read this before EXERCISE.md. Time: about 4 hours of reading and trying the examples.
> Tools: Apache Kafka 4.4 (KRaft), Spring for Apache Kafka 4.2, Kafka UI.

## 1. Why it exists

A bank processes payments from many channels (cards, SEPA transfers, instant payments) that must not
block each other. If the payment API called the ledger, the fraud check, the notification service and
the reporting system one after the other, one slow service would slow every payment, and one crash
would lose payments.

**Event streaming** solves this: the payment API writes a fact, "payment PAY-0013356 was requested",
to a durable log. Every interested service reads that log at its own pace. If a service is down, the
events wait for it. Kafka is the most common log for this in banks (payments, card authorisations,
fraud scoring, core-banking change feeds).

Two hard facts come with it, and this lab is about them:

- **Delivery is at-least-once.** After a crash or a rebalance, a consumer can receive the same event
  again. Booking a payment twice is the worst bug a bank can have, so consumers must be
  **idempotent**: processing the same event twice has the same effect as once.
- **Some messages are broken.** A consumer that throws on an unreadable message, retries forever and
  blocks the whole partition stops all payments. Unreadable messages go to a **dead-letter topic**.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Broker | A Kafka server. Here: one broker in KRaft mode (no ZooKeeper since Kafka 4.0) |
| Topic | A named log of records, e.g. `payments.requested` |
| Partition | A topic is split into partitions; order is guaranteed **only inside one partition** |
| Record | Key + value + headers + timestamp. The **key** decides the partition (same key → same partition) |
| Offset | Position of a record in a partition. Consumers commit the offset they have processed |
| Consumer group | Consumers sharing a `group.id` split the partitions between them: scale-out |
| Rebalance | Partitions move between consumers of a group (a consumer joins, leaves or crashes) |
| At-least-once | Process, then commit the offset. A crash between the two → the record is delivered again |
| Idempotent consumer | Remembers what it has processed (e.g. a table of `paymentId`s) and skips repeats |
| Poison message | A record the consumer can never process (bad JSON, wrong type) |
| DLT | Dead-letter topic, e.g. `payments.requested.DLT`, where poison messages are parked for humans |
| Business rejection | A readable event that breaks a rule (amount ≤ 0). Not poison: it gets a normal reply event |

## 3. How it works

```mermaid
flowchart LR
    api[Payment API] -- "key = debitAccount" --> req[(payments.requested)]
    req --> c[Your consumer<br/>group payments-consumer]
    c -- "new paymentId, valid" --> booked[(payments.booked)]
    c -- "valid JSON, breaks a rule" --> rej[(payments.rejected)]
    c -- "unreadable" --> dlt[(payments.requested.DLT)]
    c -. "paymentId already seen" .-> skip[skip, no effect]
```

Why the key matters: all payments of `ACC-000005` share the key `ACC-000005`, so they land in the
same partition and are processed in order. A debit followed by a credit on the same account must not
be swapped. Payments of different accounts run in parallel on other partitions.

## 4. Annotated examples

### 4.1 Spring Boot configuration

```yaml
spring:
  kafka:
    bootstrap-servers: localhost:9092
    consumer:
      group-id: payments-consumer
      auto-offset-reset: earliest   # a new group starts from the beginning of the topic
    producer:
      acks: all                     # wait for the record to be safely written
```

Dependency: `org.springframework.boot:spring-boot-starter-kafka` (Spring Boot 4). Keys and values
are `String` by default: you parse JSON yourself, so you decide what happens with bad JSON.

### 4.2 A listener

```java
@KafkaListener(topics = "payments.requested")
void onPaymentRequested(ConsumerRecord<String, String> record) {
    PaymentRequested event = parse(record.value());       // throws on bad JSON -> error handler
    if (processed.contains(event.paymentId())) {
        return;                                          // duplicate delivery: no effect
    }
    if (event.amountMinor() <= 0) {
        kafka.send("payments.rejected", record.key(), toJson(new Rejected(event.paymentId(), "amount must be positive")));
        return;
    }
    kafka.send("payments.booked", event.debitAccount(), toJson(Booked.from(event, Instant.now()))).join();
    processed.add(event.paymentId());                     // mark only after the send succeeded:
                                                         // marking first would drop the booking on a retry
}
```

Spring Boot 4 uses **Jackson 3**: the package is `tools.jackson.databind`, not
`com.fasterxml.jackson.databind`. Inject the auto-configured `ObjectMapper`/`JsonMapper`.

### 4.3 Dead-letter topic with the error handler

```java
@Bean
DefaultErrorHandler errorHandler(KafkaTemplate<String, String> template) {
    var recoverer = new DeadLetterPublishingRecoverer(template,
            (record, ex) -> new TopicPartition(record.topic() + ".DLT", -1));   // -1: let Kafka pick
    var handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 2L)); // 2 retries, 1 s apart
    handler.addNotRetryableExceptions(JacksonException.class);                   // bad JSON never gets better
    return handler;
}
```

Spring Boot wires a single `DefaultErrorHandler` bean into the listener container. Name the DLT
explicitly. In Spring Kafka 4.x (Boot 4.2) `DeadLetterPublishingRecoverer` names the dead-letter topic `<topic>-dlt`
by default (it was `<topic>.DLT` in 3.x). Our contract says `.DLT`, so pass a destination resolver:
`new DeadLetterPublishingRecoverer(template, (rec, ex) -> new TopicPartition(rec.topic() + ".DLT", -1))`
(partition -1 lets Kafka choose). Mixing up the two names is a classic "where did my message go" bug. The DLT record keeps the
original value and gets headers with the exception class and message, which is what an operator needs.

### 4.4 Idempotency, properly

In this lab an in-memory `Set<String>` of payment ids is enough to pass the checks. Say in your
README why it is **not** enough in production: it is lost on restart, and two instances do not share
it. The production answer (used in M03) is a table with a unique constraint, written in the **same
database transaction** as the business effect:

```sql
create table processed_event (event_id varchar(64) primary key, processed_at timestamptz not null);
-- insert ... on conflict do nothing; if 0 rows inserted -> duplicate, skip
```

### 4.5 Command-line tools (inside the compose container)

In **Git Bash on Windows**, start with `export MSYS_NO_PATHCONV=1`, otherwise Git Bash turns
`/opt/kafka/...` into `C:/Program Files/Git/opt/...` and the command is not found. PowerShell is fine.

```bash
docker compose exec kafka /opt/kafka/bin/kafka-topics.sh --bootstrap-server localhost:9092 --list
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic payments.booked --from-beginning --property print.key=true
docker compose exec kafka /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 \
  --describe --group payments-consumer          # LAG = records not processed yet
```

## 5. Common mistakes

- **No key, or a random key.** Events of one account spread over partitions and get reordered.
- **Retrying poison messages forever.** The partition is blocked; every payment behind it waits.
- **Sending bad business data to the DLT.** A zero amount is a business answer (`rejected`), not a broken message.
- **Idempotency key = Kafka offset.** Offsets change if the topic is re-created or the event is re-sent by the producer; use the business id (`paymentId`).
- **Auto-commit with async work.** Offsets are committed before the work is done; a crash loses events.
- **One consumer per topic per service "to be safe".** Use one group per service; scale by partitions.

## 6. Interview questions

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

## 7. Further reading (in this order)

1. Apache Kafka documentation, "Design" (log, partitions, consumer groups, delivery semantics): https://kafka.apache.org/documentation/#design
2. Spring for Apache Kafka reference, "Receiving messages" and "Handling exceptions": https://docs.spring.io/spring-kafka/reference/
3. Confluent, "Error handling patterns in Kafka": https://www.confluent.io/blog/error-handling-patterns-in-kafka/
4. Kafka KRaft operations: https://kafka.apache.org/documentation/#kraft
