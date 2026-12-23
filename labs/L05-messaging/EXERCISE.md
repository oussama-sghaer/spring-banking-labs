# L05 — RabbitMQ, JMS (Artemis) and Spring Integration: exercise

## Goal

Build the notification router LedgerFlow's `notification-service` (M05) will reuse: payment outcome
events arrive on a RabbitMQ **topic** exchange, rejected payments become customer notifications that
a **fanout** exchange copies to every channel, poison events are **dead-lettered by the broker**
after 3 redeliveries, a legacy system sends notification commands over **JMS** and gets a reply, and
a **Spring Integration** flow forwards SMS notifications from RabbitMQ to a JMS queue.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Ports: this lab and the LedgerFlow stack share host ports (5432–5434, 6379, 8180, 9092, 5672). Run
  `docker compose down` in the other one first, or `up` fails with "port is already allocated".
- Read `COURSE.md`. Finish L03 (you reuse the idea of a dead-letter destination).
- `docker compose up -d` here starts RabbitMQ (`localhost:5672`, UI http://localhost:15672) and
  Apache Artemis (`localhost:61616`, console http://localhost:8161).
- Run the checks: `./gradlew :L05-messaging:test`. 6 checks fail. They start their own RabbitMQ and
  Artemis with Testcontainers, publish and read with plain AMQP/JMS clients, and never declare
  anything: **your app declares the whole topology**.

## The contract

**RabbitMQ topology (declared by your app)**

| Name | Type | Bindings / arguments |
|---|---|---|
| `payments.events` | topic exchange | — |
| `audit.all` | queue | bound to `payments.events` with `payment.#` (your app does **not** consume it) |
| `notifications.rejected` | **quorum** queue, `x-delivery-limit` = 3, dead-letter exchange `payments.dlx`, dead-letter routing key `notifications.rejected` | bound to `payments.events` with `payment.rejected.*`; your app consumes it |
| `payments.dlx` | direct exchange | — |
| `notifications.rejected.dlq` | queue | bound to `payments.dlx` with `notifications.rejected` |
| `customer.notifications` | fanout exchange | — |
| `notify.email`, `notify.push` | queues | bound to `customer.notifications` (not consumed by your app) |
| `notify.sms` | queue | bound to `customer.notifications`; consumed by your Spring Integration flow |

**Messages**

| Where | Body |
|---|---|
| `payments.events`, key `payment.<booked\|rejected>.<sepa\|instant\|swift>` | `{"paymentId","customerId","debtorAccount","amountMinor","currency","status","reason"}` |
| `customer.notifications` (you publish) | `{"notificationId","customerId","text"}`; for a rejection `text` contains the paymentId and the reason |
| JMS queue `notifications.commands` (Artemis) | request `{"customerId","text"}` with `JMSReplyTo` and `JMSCorrelationID`; you publish the notification on `customer.notifications` and reply `{"notificationId","status":"QUEUED"}` with the same correlation id |
| JMS queue `sms.outbound` (Artemis, you send) | text `LedgerFlow: <text>`, at most 160 characters, string property `customerId` |

A body that is not valid JSON on `notifications.rejected` makes your listener throw; the message
goes back to the queue, and after 3 redeliveries **RabbitMQ** moves it to the DLQ (`x-death` reason
`delivery_limit`). Do not publish to the DLQ yourself.

## Steps

1. Add `spring-boot-starter-rabbitmq` (in Spring Boot 4 `spring-boot-starter-amqp` is the generic
   AMQP 1.0 client: it does not give you `RabbitTemplate`), `spring-boot-starter-artemis`,
   `spring-boot-starter-integration`, `org.springframework.integration:spring-integration-amqp`,
   `org.springframework.integration:spring-integration-jms`, `spring-boot-starter-json`.
   Configure `spring.rabbitmq.*` and `spring.artemis.mode=native`, `spring.artemis.broker-url`.
2. Topology: one `@Bean Declarables` with the exchanges, queues (`QueueBuilder.durable(...).quorum().deliveryLimit(3).deadLetterExchange(...)`) and bindings.
3. `@RabbitListener(queues = "notifications.rejected")`: parse the event, publish a notification to
   `customer.notifications` with `RabbitTemplate`.
4. `@JmsListener(destination = "notifications.commands")` returning the reply body: Spring sends it
   to `JMSReplyTo` and copies the correlation id.
5. Spring Integration: an `IntegrationFlow` bean from `Amqp.inboundAdapter(connectionFactory, "notify.sms")`,
   enrich a `customerId` header, transform to the SMS text, `Jms.outboundAdapter(...).destination("sms.outbound")`.
6. Run the checks until they pass.

## Done when

- [ ] `./gradlew :L05-messaging:test` passes: 6 checks, 0 failures.
- [ ] `README.md` in this folder explains in your words: topic vs fanout vs direct, why the
      redelivery limit belongs to the broker (quorum queue) and not to a counter in your code, and
      when you would pick JMS/Artemis, RabbitMQ or Kafka in a bank.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Replay of `assets/payment-events.jsonl` | totals per queue as in `assets/README.md` (753 / 60 / 60 / 60 / 5) |
| Throughput | events per second through `notifications.rejected` (management UI, "Message rates") with 1 and with 4 concurrent consumers (`spring.rabbitmq.listener.simple.concurrency`) |
| Time to dead-letter a poison event | publish time vs `x-death` time |
| JMS round trip latency | 100 requests, p50/p95 |

## Stretch goals

- Publisher confirms and mandatory returns: prove a message to an unroutable key is noticed.
- Replace the quorum delivery limit with a retry topology (TTL wait queue + DLX back to the main queue) for delayed retries.
- Add a Spring Integration `router` that sends `customerId` ending in an even digit to e-mail only.
- Durable JMS topic subscription for a second legacy consumer.

## How to verify

The checks start red. Expected first failure:
`NotificationRoutingCheck > topic_exchange_routes_every_payment_event_to_the_audit_queue() FAILED ... AssertionError: exchange 'payments.events' is not declared (your app declares the topology)`.
