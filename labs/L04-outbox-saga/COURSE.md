# L04 — Transactional outbox and sagas: course

> Read this before EXERCISE.md. Time: about 4 hours of reading and trying the examples.
> Builds on L03 (Kafka). Tools: Spring Boot 4.2, PostgreSQL 18, Kafka 4.4, Flyway.

## 1. Why it exists

A transfer between two accounts held by two different services cannot use one database
transaction: the accounts service has its own database. Banks still need the transfer to end in a
clean state: either both sides happened, or neither did. Two patterns make this work without a
distributed transaction (XA/2PC), which most modern systems avoid because it is slow and fragile.

- **Transactional outbox.** A service must change its database *and* send a message. Doing both
  separately is the **dual-write problem**: commit then crash = message lost; send then rollback =
  message about something that never happened. The outbox solves it: write the message into an
  `outbox` table **in the same transaction** as the business change; a separate **relay** publishes
  the rows to Kafka afterwards and marks them as published.
- **Saga.** A long business operation split into local steps, each in its own transaction. If a later
  step fails, earlier steps are undone by **compensating actions** (not rollbacks: the debit really
  happened, so you issue a refund).

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Dual write | Changing two systems (DB + broker) without one transaction. Always eventually inconsistent |
| Outbox | Table holding messages to publish, written in the business transaction |
| Relay / message relay | Process that reads unpublished outbox rows, publishes them, marks them published |
| Polling publisher | A relay that polls the table (this lab). Alternative: CDC with Debezium reading the WAL |
| Saga | Sequence of local transactions with compensations |
| Orchestration | One component (the orchestrator) sends commands and reacts to replies. This lab |
| Choreography | No central component: each service reacts to the others' events. Harder to follow |
| Command / reply | "Debit ACC-1 by 12.00" / "Debit done" or "Debit failed: insufficient funds" |
| Compensation | Business action that semantically undoes a step (REFUND undoes DEBIT) |
| Pivot step | The step after which the saga can only go forward. Here: the CREDIT succeeding |
| Saga state | Stored per saga instance: STARTED, DEBITED, COMPLETED, REJECTED, COMPENSATING, COMPENSATED |

## 3. How it works

```mermaid
stateDiagram-v2
    [*] --> STARTED: POST /transfers (transfer row + DEBIT in outbox, one transaction)
    STARTED --> DEBITED: DEBIT ok (CREDIT in outbox)
    STARTED --> REJECTED: DEBIT failed
    DEBITED --> COMPLETED: CREDIT ok
    DEBITED --> COMPENSATING: CREDIT failed (REFUND in outbox)
    COMPENSATING --> COMPENSATED: REFUND ok
    COMPENSATING --> COMPENSATION_FAILED: REFUND failed (alert a human)
```

Every arrow is one local transaction: read the reply, update the saga state, write the next command
into the outbox. The relay publishes it. Because replies can be delivered twice (L03), each reply's
`commandId` is stored in a `processed_reply` table in the same transaction: a second copy is ignored.

## 4. Annotated examples

### 4.1 Writing to the outbox in the business transaction

```java
@Transactional
public String start(TransferRequest request) {
    String id = UUID.randomUUID().toString();
    jdbc.update("insert into transfer (id, from_account, to_account, amount_minor, currency, state) values (?,?,?,?,?,'STARTED')",
            id, request.fromAccount(), request.toAccount(), request.amountMinor(), request.currency());
    outbox.add(id, "accounts.commands", id, debitCommand(id, request));   // same connection, same transaction
    return id;                                                             // commit: both rows, or neither
}
```

`outbox.add` must not call Kafka. It only inserts a row. That is the whole trick.

### 4.2 The relay (polling publisher)

```java
@Scheduled(fixedDelay = 200)
@Transactional
void relay() throws Exception {
    var rows = jdbc.queryForList("""
            select id, topic, message_key, payload from outbox
            where published_at is null order by created_at limit 100
            for update skip locked""");          // two app instances never publish the same row
    for (var row : rows) {
        kafka.send(topic(row), key(row), payload(row)).get();   // wait for the broker's ack
        jdbc.update("update outbox set published_at = now() where id = ?", row.get("id"));
    }
}
```

If the app dies after `send` but before the commit, the row is published again on restart:
the outbox gives **at-least-once**, so consumers stay idempotent. Clean up published rows with a
scheduled `delete ... where published_at < now() - interval '7 days'`.

### 4.3 Reacting to a reply, idempotently

```java
@KafkaListener(topics = "accounts.replies")
@Transactional
void onReply(String value) {
    Reply reply = parse(value);
    if (jdbc.update("insert into processed_reply (command_id) values (?) on conflict do nothing", reply.commandId()) == 0) {
        return;                                    // already handled
    }
    Transfer t = transfers.load(reply.transferId());
    switch (reply.type()) { /* DEBIT, CREDIT, REFUND: see the state diagram */ }
}
```

### 4.4 Failure injection

You cannot trust recovery code you never saw run. In this lab a request header
`X-Chaos: fail-after-outbox-insert` makes the service throw **after** writing the outbox row and
**before** the commit. The check proves nothing leaks: no transfer, no outbox row, no command. Keep
chaos switches behind a property that is off in production (`lab.chaos.enabled`), and say so in
the README.

## 5. Common mistakes

- **Publishing inside the transaction** ("send, then commit"): a rollback leaves a published lie.
- **Publishing after commit in the same method** without an outbox: a crash in between loses the message.
- **Compensating with a rollback.** The debit was committed in another service; only a REFUND undoes it.
- **No idempotency on replies.** A duplicate DEBIT reply sends two CREDITs: money created.
- **Saga state only in memory.** A restart forgets which transfers are half done.
- **No final failure state.** If the REFUND fails too, park it in `COMPENSATION_FAILED` and alert.
- **Outbox table growing forever.** Purge published rows.

## 6. Interview questions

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

## 7. Further reading (in this order)

1. Chris Richardson, "Pattern: Transactional outbox": https://microservices.io/patterns/data/transactional-outbox.html
2. Chris Richardson, "Pattern: Saga": https://microservices.io/patterns/data/saga.html
3. Hector Garcia-Molina and Kenneth Salem, "Sagas" (1987), the original paper (ACM SIGMOD).
4. Debezium documentation, "Outbox Event Router": https://debezium.io/documentation/reference/transformations/outbox-event-router.html
