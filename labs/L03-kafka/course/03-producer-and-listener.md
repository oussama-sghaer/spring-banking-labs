# Chapter 3: The till and the loyalty card, in Spring

> 45 minutes, most of it typing. You need beans and constructor injection
> ([L01, chapter 1](../../L01-ci-quality/course/01-how-spring-boot-starts.md)).

You will write two small classes: a till that sells six lattes, and a loyalty service that gives stamps.

**Set up the playground.** Create the package `io.github.oussamasghaer.labs.l03.cafe` inside this lab's
`src/main/java`. Everything from chapters 3 to 6 goes there. **Take it out of `src` whenever you work on the
bank**, because its error handler (chapter 4) would also act on your bank code.

## 3.1 Two dependencies and a configuration

In this lab's `build.gradle.kts`, inside `dependencies { … }`:

```kotlin
implementation("org.springframework.boot:spring-boot-starter-kafka")
implementation("org.springframework.boot:spring-boot-starter-json")
```

And a new file, `src/main/resources/application.yml`:

```yaml
spring:
  kafka:
    bootstrap-servers: localhost:9092
    consumer:
      group-id: loyalty
      auto-offset-reset: earliest
    producer:
      acks: all
```

| Setting | In plain words |
|---|---|
| `bootstrap-servers` | Where Kafka lives |
| `group-id` | The name on our bookmark |
| `auto-offset-reset: earliest` | No bookmark yet? Start at page one |
| `acks: all` | "Written" means safely written, not "I think I sent it" |

The default of the third one is `latest`: a new group ignores everything that is already in the topic. Many
people lose an afternoon to this: "my consumer works, but it receives nothing".

## 3.2 The event, and the topic

```java
// OrderPlaced.java
record OrderPlaced(String orderId, String customer, String drink) {}
```

```java
// CafeTopics.java
@Configuration
class CafeTopics {

    @Bean
    NewTopic ordersPlaced() {
        return TopicBuilder.name("orders.placed").partitions(3).replicas(1).build();
    }
}
```

When the app starts, Spring looks for `NewTopic` beans and creates the topics that are missing. Without this,
the broker may create a topic by itself the first time somebody writes to it, with settings that nobody
chose. A typing mistake then gives you a new, empty topic instead of an error.

## 3.3 The producer

```java
// Till.java
@Component
class Till implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(Till.class);

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;

    Till(KafkaTemplate<String, String> kafka, JsonMapper json) {
        this.kafka = kafka;
        this.json = json;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!args.containsOption("sell")) {
            return;
        }
        int number = 1;
        for (String customer : List.of("mia", "tom", "mia", "zoe", "tom", "mia")) {
            sell(new OrderPlaced("ORD-" + number++, customer, "latte"));
        }
    }

    private void sell(OrderPlaced order) {
        var result = kafka.send("orders.placed", order.customer(), json.writeValueAsString(order)).join();
        var place = result.getRecordMetadata();
        log.info("sold {} to {}: partition {}, offset {}",
                order.orderId(), order.customer(), place.partition(), place.offset());
    }
}
```

Piece by piece:

- **`ApplicationRunner`**: Spring calls `run` once, when everything is ready. We only sell if the app was
  started with `--sell`.
- **`KafkaTemplate<String, String>`**: the pen. Spring Boot made it from your `application.yml`. Key and value
  are both text.
- **`JsonMapper`**: turns an object into JSON and back. Spring Boot 4 uses Jackson 3, so the import is
  `tools.jackson.databind.json.JsonMapper`. If your IDE offers `com.fasterxml.jackson…`, that is the old one.
- **`kafka.send(topic, key, value)`**: here is the key from chapter 2.
- **`.join()`**: the small word that matters.

<details>
<summary><b>Predict first:</b> what could go wrong if you leave out <code>.join()</code>?</summary>

`send` does not wait for Kafka's answer. It puts the record in a buffer, gives you a `CompletableFuture`, and a
background thread does the rest. If Kafka refuses the record a second later, the error is inside that future,
and your code never looks. Your method has already said "sold!".

`join()` waits for the answer and throws if it failed. It costs speed, because you wait for every record. When
speed matters, do not wait, but do react: `kafka.send(…).whenComplete((result, error) -> …)`. What you must
never do is ignore the future.
</details>

## 3.4 The consumer

```java
// LoyaltyListener.java
@Component
class LoyaltyListener {

    private static final Logger log = LoggerFactory.getLogger(LoyaltyListener.class);

    private final JsonMapper json;
    private final Map<String, Integer> stamps = new ConcurrentHashMap<>();

    LoyaltyListener(JsonMapper json) {
        this.json = json;
    }

    @KafkaListener(topics = "orders.placed")
    void onOrderPlaced(ConsumerRecord<String, String> message) {
        log.info("read partition {} offset {}: {}", message.partition(), message.offset(), message.value());
        OrderPlaced order = json.readValue(message.value(), OrderPlaced.class);
        int total = stamps.merge(order.customer(), 1, Integer::sum);
        log.info("{} now has {} stamps", order.customer(), total);
    }
}
```

You never call this method. Remember the *inversion of control* from L01: Spring calls you. Behind
`@KafkaListener` there is a thread with a simple life:

```mermaid
flowchart LR
    A["poll: give me new records"] --> B["call your method<br/>for each record"]
    B --> C["commit: move the bookmark"]
    C --> A
```

Keep this picture. Chapters 4, 5 and 6 are only three questions about it: what if *B* fails, what if the power
goes off between *B* and *C*, and what if two apps do this together?

**Why `ConsumerRecord` and not simply `OrderPlaced`?** Spring can convert the JSON for you. Then a broken
message fails *before* your code, in the converter, and that is harder to see. With the raw text, you decide.
It is a good way to start.

## 3.5 Run it

From the root of the repository:

```bash
./gradlew :L03-kafka:bootRun --args='--sell'
```

```
sold ORD-1 to mia: partition 1, offset 0
sold ORD-2 to tom: partition 0, offset 0
sold ORD-3 to mia: partition 1, offset 1
sold ORD-4 to zoe: partition 2, offset 0
sold ORD-5 to tom: partition 0, offset 1
sold ORD-6 to mia: partition 1, offset 2
loyalty: partitions assigned: [orders.placed-0, orders.placed-1, orders.placed-2]
read partition 2 offset 0: {"orderId":"ORD-4","customer":"zoe","drink":"latte"}
zoe now has 1 stamps
read partition 1 offset 0: {"orderId":"ORD-1","customer":"mia","drink":"latte"}
mia now has 1 stamps
read partition 1 offset 1: {"orderId":"ORD-3","customer":"mia","drink":"latte"}
mia now has 2 stamps
read partition 1 offset 2: {"orderId":"ORD-6","customer":"mia","drink":"latte"}
mia now has 3 stamps
read partition 0 offset 0: {"orderId":"ORD-2","customer":"tom","drink":"latte"}
tom now has 1 stamps
read partition 0 offset 1: {"orderId":"ORD-5","customer":"tom","drink":"latte"}
tom now has 2 stamps
```

(The times and the logger names are cut. Your lines may come in another order, because the till and the
listener work in two threads.)

Compare with chapter 2. `mia` is in partition 1 again: it is the same hash. Each customer's orders are read in
the right order, and here zoe's order, number 4, is read first. That is correct Kafka behaviour. If it were a
problem for your business, your key would be wrong.

The app does not stop: it waits for new orders. Stop it with `Ctrl+C`, and start it again **without** `--sell`.

<details>
<summary><b>Predict first:</b> how many stamps does Mia have after this restart?</summary>

None. Nothing is read at all, because the bookmark of the group `loyalty` is at the end. But our stamps lived
in a `Map`, in memory, and the memory is gone. The bookmark survived and the stamps did not.

You could read everything again with a new group name:
`--args='--spring.kafka.consumer.group-id=loyalty2'`. That is a small replay. But the real lesson is that
**the bookmark and the result of your work are stored in two different places**. Chapter 5 is about what
happens when they disagree.
</details>

## 3.6 Common mistakes

| Symptom | Reason |
|---|---|
| The app starts and reads nothing | The group has a bookmark at the end, or `auto-offset-reset` is missing |
| `Connection to node -1 … could not be established` | Kafka is not running, or the address is wrong |
| The listener is never called, with no error | The class is not a bean: `@Component` is missing, or the package is not scanned |
| Fields that are `null`, or an error about an unknown property | Your record does not match the JSON. Compare the names letter by letter |

## Say it in your own words

1. What does `auto-offset-reset: earliest` do, and when is it ignored? (3.1)
2. Why must you not ignore the result of `send`? (3.3)
3. What are the three steps in the life of a listener thread? (3.4)
4. Why did Mia lose her stamps after the restart? (3.5)

You can now do **steps 1 to 3** of [EXERCISE.md](../EXERCISE.md), or finish the café first. If you go to the
bank now, move the `cafe` package out of `src` and bring it back for chapter 4.

Next: [Chapter 4, messages that hurt](04-messages-that-hurt.md)
