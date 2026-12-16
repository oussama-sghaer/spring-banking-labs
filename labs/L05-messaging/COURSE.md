# L05 — RabbitMQ, JMS (Artemis) and Spring Integration: course

> Read this before EXERCISE.md. Time: about 4 hours of reading and trying the examples.
> Tools: RabbitMQ 4.4, Apache Artemis 2.57 (JMS 3.1 / Jakarta Messaging), Spring Boot 4.2, Spring AMQP, Spring Integration.

## 1. Why it exists

Kafka (L03) is a log: great for event streams you replay. Banks also run plenty of classic
**message brokers**, and job postings ask for them by name:

- **RabbitMQ** routes each message to queues by rules (exchanges and bindings), then deletes it once
  a consumer acknowledged it. Perfect for work distribution and notifications: "send this SMS once".
- **JMS** (Jakarta Messaging) is the Java standard API that decades of core banking, card and
  payment systems speak, on IBM MQ, ActiveMQ or **Artemis**. You will meet JMS queues in any bank
  that has a mainframe or a vendor package.
- **Spring Integration** implements the *Enterprise Integration Patterns* (router, transformer,
  channel adapter...) so you can connect RabbitMQ, JMS, files, SFTP, HTTP with declarative flows
  instead of glue code.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Exchange | RabbitMQ entry point; publishers never send to a queue directly |
| Binding / binding key | Rule linking an exchange to a queue |
| Routing key | Label on a message (`payment.rejected.sepa`) matched against binding keys |
| Direct exchange | Exact match of routing key |
| Topic exchange | Pattern match: `*` one word, `#` zero or more words |
| Fanout exchange | Copies every message to every bound queue, ignores keys |
| Ack / nack / reject | Consumer confirms, or refuses (with or without requeue) |
| Classic vs quorum queue | Quorum = replicated (Raft), durable, has a **delivery limit**; the default choice for important data |
| `x-delivery-limit` | Redeliveries allowed before a quorum queue dead-letters the message |
| DLX / DLQ | Dead-letter exchange / queue receiving rejected, expired or over-delivered messages; `x-death` header says why |
| Prefetch | How many unacked messages a consumer may hold |
| JMS queue vs topic | Point-to-point (one consumer gets it) vs publish-subscribe |
| `JMSReplyTo`, `JMSCorrelationID` | Request/reply: where to answer, and which request the answer belongs to |
| Temporary queue | Queue that lives as long as the JMS connection; typical reply destination |
| EIP | Enterprise Integration Patterns (Hohpe and Woolf, 2003) |
| Channel adapter | Spring Integration endpoint connecting a flow to an external system (AMQP, JMS, file) |
| Transformer / header enricher / router | Change the payload / add headers / choose the next channel |

## 3. How it works

```mermaid
flowchart LR
    P[payment events] -->|payment.booked.sepa<br/>payment.rejected.instant| X{{payments.events<br/>topic}}
    X -->|payment.#| A[(audit.all)]
    X -->|payment.rejected.*| R[(notifications.rejected<br/>quorum, delivery-limit 3)]
    R -->|@RabbitListener| N[Notifier]
    R -. 3 redeliveries .-> D{{payments.dlx}} --> DLQ[(notifications.rejected.dlq)]
    J[legacy system] -->|JMS notifications.commands<br/>ReplyTo + CorrelationID| N
    N -->|reply QUEUED| J
    N --> F{{customer.notifications<br/>fanout}}
    F --> E[(notify.email)]
    F --> PU[(notify.push)]
    F --> S[(notify.sms)]
    S -->|Spring Integration flow:<br/>AMQP in, enrich, transform, JMS out| O[JMS sms.outbound]
```

## 4. Annotated examples

### 4.1 Declaring the topology

```java
@Bean
Declarables topology() {
    var events = new TopicExchange("payments.events");                       // durable by default
    var rejected = QueueBuilder.durable("notifications.rejected")
            .quorum()                                                       // x-queue-type=quorum
            .deliveryLimit(3)                                               // broker counts redeliveries
            .deadLetterExchange("payments.dlx")
            .deadLetterRoutingKey("notifications.rejected")
            .build();
    return new Declarables(events, rejected,
            BindingBuilder.bind(rejected).to(events).with("payment.rejected.*"));   // * = exactly one word
}
```

`RabbitAdmin` (auto-configured) declares these when the first connection opens. Declarations are
idempotent, but changing the arguments of an existing queue fails (`PRECONDITION_FAILED`): delete it first.

### 4.2 Consuming and redelivery

```java
@RabbitListener(queues = "notifications.rejected")
public void onRejected(String body) {
    PaymentEvent event = json.readValue(body, PaymentEvent.class);   // throws on poison
    notifier.publish(event.customerId(), "Payment " + event.paymentId() + " was rejected: " + event.reason());
}
```

An exception makes Spring AMQP **nack with requeue**; the quorum queue increments the delivery
count and dead-letters the message after the limit. Spring treats a few errors as fatal (for
example a `MessageConversionException` from its own converter) and rejects them **without** requeue:
they go straight to the DLX.

### 4.3 JMS request/reply on Artemis

```java
@JmsListener(destination = "notifications.commands")
public String onCommand(String body) {          // the return value is the reply
    String id = notifier.publish(...);
    return "{\"notificationId\":\"" + id + "\",\"status\":\"QUEUED\"}";
}
```

Spring sends the reply to the request's `JMSReplyTo` and sets `JMSCorrelationID` to the request's
correlation id (or its message id). The caller waits on a temporary queue.

### 4.4 A Spring Integration flow

```java
@Bean
IntegrationFlow smsFlow(ConnectionFactory rabbit, jakarta.jms.ConnectionFactory jms) {
    return IntegrationFlow.from(Amqp.inboundAdapter(rabbit, "notify.sms"))       // channel adapter in
            .enrichHeaders(h -> h.headerFunction("customerId", m -> customerIdOf(m.getPayload())))
            .transform(String.class, body -> sms(body))                              // "LedgerFlow: ...", <= 160 chars
            .handle(Jms.outboundAdapter(jms).destination("sms.outbound"))             // channel adapter out
            .get();
}
```

Headers of simple types become JMS properties (`customerId`). No `MessageListener`, no `JmsTemplate`
code: the flow is the integration.

## 5. Common mistakes

- **Publishing to a queue name** with the default exchange everywhere: you lose routing and fan-out.
- **Auto-ack** (`acknowledge-mode: none`): a crash after delivery loses the message.
- **Infinite requeue loops** on classic queues: a poison message spins at full CPU. Use a quorum delivery limit or a retry interceptor.
- **Dead-lettering by hand** (catch, publish to the DLQ, ack): you lose `x-death` and can lose the message if the publish fails.
- **Exclusive consumer of a test queue**: two consumers on one queue compete; each message goes to one of them.
- **Ignoring prefetch**: one slow consumer hoards thousands of messages.
- **`spring-boot-starter-amqp` in Spring Boot 4** when you meant RabbitMQ: use `spring-boot-starter-rabbitmq`.
- **JMS topics for work distribution**: every subscriber gets every message; use a queue.

## 6. Interview questions

1. **RabbitMQ vs Kafka?** Rabbit: smart broker, per-message routing, deleted on ack, work queues. Kafka: dumb broker, ordered replayable log, consumer groups track offsets.
2. **Topic vs fanout vs direct exchange?** Pattern match on the key / copy to all bound queues / exact key match.
3. **What does `#` match vs `*`?** `#` zero or more words, `*` exactly one word.
4. **How do you handle poison messages in RabbitMQ?** Limited retries (quorum delivery limit or retry interceptor) then a DLX/DLQ, with alerts and a replay tool.
5. **Why quorum queues?** Replicated with Raft, survive node loss, poison-message handling; classic mirrored queues are removed in RabbitMQ 4.
6. **What is JMS and why is it still everywhere in banking?** A standard Java messaging API; IBM MQ and similar brokers behind core systems all speak it.
7. **How does JMS request/reply work?** Request carries `JMSReplyTo` and a correlation id; the responder answers there with the same correlation id.
8. **Queue vs topic in JMS?** One consumer per message vs one copy per subscriber (durable subscriptions survive disconnects).
9. **What problem does Spring Integration solve?** Declarative implementations of EIPs and adapters, so integrations are configuration plus small functions.
10. **How do you guarantee a message was accepted by RabbitMQ?** Publisher confirms (and mandatory flag for unroutable messages), persistent messages on durable queues.

## 7. Further reading (in this order)

1. RabbitMQ tutorials (Java), especially 4 Routing and 5 Topics: https://www.rabbitmq.com/tutorials
2. RabbitMQ, quorum queues and poison message handling: https://www.rabbitmq.com/docs/quorum-queues
3. RabbitMQ, dead letter exchanges: https://www.rabbitmq.com/docs/dlx
4. Spring AMQP reference: https://docs.spring.io/spring-amqp/reference/
5. Apache Artemis documentation: https://artemis.apache.org/components/artemis/documentation/
6. Spring Integration reference, Java DSL: https://docs.spring.io/spring-integration/reference/dsl.html
7. Gregor Hohpe and Bobby Woolf, Enterprise Integration Patterns: https://www.enterpriseintegrationpatterns.com/
