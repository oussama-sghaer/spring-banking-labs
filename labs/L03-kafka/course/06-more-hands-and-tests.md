# Chapter 6: More hands, and tests you can trust

> 40 minutes. Friday evening, the café is full, and one loyalty service is not enough.

## 6.1 Two baristas, three notebooks

Start the app in **two terminals**, both with the same group:

```bash
./gradlew :L03-kafka:bootRun --args='--spring.kafka.consumer.group-id=friday'
```

Watch the first terminal when the second one joins:

```
Terminal 1
15:20:28.184  friday: partitions assigned: [orders.placed-0, orders.placed-1, orders.placed-2]
15:20:40.133  friday: partitions revoked: [orders.placed-0, orders.placed-1, orders.placed-2]
15:20:40.397  friday: partitions assigned: [orders.placed-2]

Terminal 2
15:20:40.235  friday: partitions assigned: [orders.placed-0, orders.placed-1]
```

Nobody configured this. Kafka saw a second member in the group and divided the notebooks again. That is a
**rebalance**. One partition belongs to exactly one member of a group, so Mia's orders still have a single
reader, and they stay in order.

<details>
<summary><b>Predict first:</b> the topic has three partitions. What does a <i>fourth</i> barista do?</summary>

Nothing. You can try it inside one app: Spring can start several listener threads, each a member of the group.

```bash
./gradlew :L03-kafka:bootRun --args='--spring.kafka.consumer.group-id=friday --spring.kafka.listener.concurrency=4'
```

```
friday: partitions assigned: []
friday: partitions assigned: [orders.placed-1]
friday: partitions assigned: [orders.placed-0]
friday: partitions assigned: [orders.placed-2]
```

One gets an empty list. **The number of partitions is the limit for how many members can work.** That is why
you think about the number before you need it.
</details>

## 6.2 The 45 seconds

In chapter 5 the app waited a long time after the power cut. Here is the same thing with two members. We
killed the second one at 15:20:43, without a goodbye:

```
15:20:43      (terminal 2 is killed)
15:21:28.493  friday: partitions assigned: [orders.placed-0, orders.placed-1, orders.placed-2]
```

45 seconds. Members send a *heartbeat* to say "I am alive". If Kafka hears nothing for `session.timeout.ms`,
45 seconds by default, it declares the member dead and gives its notebooks to the others. An app that stops
properly says goodbye, and the others take over quickly.

Can you make it shorter? Yes, but not for free: too short, and a member that is only slow for a moment is
declared dead. The notebooks move around, and work is repeated.

And this is the third source of duplicates that chapter 5 promised. When a partition moves, the new owner
starts at the last **bookmark**, not at the last order that was finished. So scaling up is one more reason to
be idempotent.

There is a second clock. If your method needs too long between two polls (`max.poll.interval.ms`, 5 minutes),
Kafka decides that you are stuck, and takes your partitions away too. Do not do 10-minute jobs in a listener.

## 6.3 Is it keeping up?

Stop everything. Put some orders in the topic (chapter 4 shows the command, with JSON) and ask:

```bash
k kafka-consumer-groups --describe --group friday
```

```
Consumer group 'friday' has no active members.
GROUP   TOPIC          PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG  CONSUMER-ID
friday  orders.placed  0          4               9               5    -
friday  orders.placed  1          3               4               1    -
friday  orders.placed  2          1               1               0    -
```

| You see | It means |
|---|---|
| Lag goes up at lunch and down after | Normal. That is what the book is for |
| Lag only goes up | Too slow. Make the work faster, or add members (up to the number of partitions) |
| Lag grows in **one** partition | A very busy key, or a poison message that is retried for ever |
| `no active members` | Nobody is there. Look at the app, not at Kafka |

Look at the lag per partition, not only the total. In the exercise you watch it during a replay of 10,005
payments, once with one thread and once with three.

## 6.4 A test with a real Kafka

How do you test a listener? You could call the method yourself. That is fine for the stamp rule. But it tests
nothing of what went wrong in this lab: the annotation, the group, the error handler. For that you want a real
broker, only for the test. **Testcontainers** starts one in Docker and throws it away afterwards.

Add to `build.gradle.kts`:

```kotlin
testImplementation("org.springframework.boot:spring-boot-testcontainers")
```

Then, in `src/test/java`, in the same package:

```java
// LoyaltyListenerTest.java
@SpringBootTest(properties = "stamp-card=build/test-stamps.txt")
@Testcontainers
class LoyaltyListenerTest {

    private static final Path CARD = Path.of("build/test-stamps.txt");

    @Container
    @ServiceConnection
    static KafkaContainer broker = new KafkaContainer("apache/kafka:4.4.0");

    @Autowired
    private KafkaTemplate<String, String> kafka;

    @BeforeEach
    void throw_away_the_old_card() throws IOException {
        Files.deleteIfExists(CARD);
    }

    @Test
    void should_stamp_once_when_the_same_order_arrives_twice() {
        kafka.send("orders.placed", "mia", order("ORD-1"));
        kafka.send("orders.placed", "mia", order("ORD-1"));
        kafka.send("orders.placed", "mia", order("ORD-2"));

        await().atMost(Duration.ofSeconds(30))
                .untilAsserted(() -> assertThat(CARD).hasContent("mia ORD-1\nmia ORD-2"));
    }

    private static String order(String id) {
        return """
                {"orderId":"%s","customer":"mia","drink":"latte"}""".formatted(id);
    }
}
```

(Careful with one import: `org.testcontainers.kafka.KafkaContainer`, and not the older one in
`org.testcontainers.containers`.)

```bash
./gradlew :L03-kafka:test --tests '*LoyaltyListenerTest'
```

- **`@ServiceConnection`**: the container gets a random port. This annotation tells Spring where it is, so
  `localhost:9092` from your configuration is not used.
- **`await()`**, from Awaitility: the listener works in another thread, a little later. A check straight after
  `send` would fail. `Thread.sleep(5000)` is a bad answer: too long on your laptop, too short on a busy server.
  Awaitility asks again and again, and continues as soon as the answer is right.

<details>
<summary><b>Think:</b> why do we send ORD-2 at the end?</summary>

To prove that something did **not** happen, you need to know when to stop waiting. After the first message the
card already says `mia ORD-1`, and a test without ORD-2 could turn green *before* the duplicate is read. It
would then pass with a broken listener too.

ORD-2 has the same key, so it is in the same partition, and it is read after the duplicate. When ORD-2 is on
the card, the duplicate has been handled for sure. Call it a **marker message**.
</details>

**Prove that your test can fail:** remove the `if (card.hasStampFor(order))` block and run it again. Red?
Good. A test that you have never seen red is only a hope.

## 6.5 Challenge, without a solution

The café wants to send Mia a text message at her tenth stamp. One message, not two.

1. Which group name will the new service use? Why not `loyalty`?
2. The app crashes after the text message is sent, and before the bookmark moves. What happens?
3. A text message cannot be in your database transaction. Which of the two mistakes from section 5.3 do you
   prefer here, and how would you explain it to the owner?

## Say it in your own words

1. What is a rebalance, and what starts one? (6.1)
2. A topic has 3 partitions and you run 5 instances. What do the other 2 do? (6.1)
3. Why did it take 45 seconds to notice the dead member? (6.2)
4. Why is `Thread.sleep` a bad idea in a Kafka test, and what is the marker message for? (6.4)

Now **delete the `cafe` package** (in `src/main` and `src/test`), and do **step 7** and the measurements of
[EXERCISE.md](../EXERCISE.md).
