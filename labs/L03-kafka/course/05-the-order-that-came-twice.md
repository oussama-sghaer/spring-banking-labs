# Chapter 5: The order that came twice

> 45 minutes. The most important chapter of this lab, and a favourite of interviewers. You will need to cut the
> power.

## 5.1 A card made of paper

Until now the stamps lived in a `Map` and disappeared with the app. Real results live longer: in a database, or
on a paper card. Let us write them to a file, which survives a crash:

```java
// StampCard.java
@Component
class StampCard {

    private final Path file;

    StampCard(@Value("${stamp-card:build/stamps.txt}") Path file) {
        this.file = file;
    }

    void stamp(OrderPlaced order) {
        try {
            Files.writeString(file, order.customer() + " " + order.orderId() + "\n", CREATE, APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
```

(`CREATE` and `APPEND` come from `java.nio.file.StandardOpenOption`, as static imports.)

And the listener gets a switch that cuts the power:

```java
// LoyaltyListener.java
@Component
class LoyaltyListener {

    private static final Logger log = LoggerFactory.getLogger(LoyaltyListener.class);

    private final JsonMapper json;
    private final StampCard card;
    private final int powerCutAfter;
    private int handled;

    LoyaltyListener(JsonMapper json, StampCard card, @Value("${power-cut-after:0}") int powerCutAfter) {
        this.json = json;
        this.card = card;
        this.powerCutAfter = powerCutAfter;
    }

    @KafkaListener(topics = "orders.placed")
    void onOrderPlaced(ConsumerRecord<String, String> message) {
        log.info("read partition {} offset {}: {}", message.partition(), message.offset(), message.value());
        OrderPlaced order = json.readValue(message.value(), OrderPlaced.class);
        card.stamp(order);
        if (++handled == powerCutAfter) {
            Runtime.getRuntime().halt(1);
        }
    }
}
```

`Runtime.halt` is brutal. Java stops at once, with no goodbye and no cleaning up. It is the closest thing to
pulling the plug. (`Ctrl+C` is polite: Spring gets time to stop properly and move the bookmark.)

## 5.2 Cut the power

```bash
./gradlew :L03-kafka:bootRun --args='--spring.kafka.consumer.group-id=crash --power-cut-after=3'
```

Gradle complains with `BUILD FAILED`. Of course: you pulled the plug. The card,
`labs/L03-kafka/build/stamps.txt`, has three lines:

```
zoe ORD-4
mia ORD-1
mia ORD-3
```

<details>
<summary><b>Predict first:</b> three orders are done. You start the app again, same group, no power cut. Which order is read first?</summary>

Not the fourth! Run it:

```bash
./gradlew :L03-kafka:bootRun --args='--spring.kafka.consumer.group-id=crash'
```

It reads all of them again, **from the beginning**. The card now says:

```
zoe ORD-4
mia ORD-1
mia ORD-3
zoe ORD-4
mia ORD-1
mia ORD-3
mia ORD-6
tom ORD-2
tom ORD-5
tom ORD-7
```

The first three orders have two stamps each, for one latte each.
</details>

(Be patient after the restart. For up to 45 seconds nothing happens. Chapter 6 explains why, and it is a good
story.)

## 5.3 Why?

```mermaid
sequenceDiagram
    participant K as Kafka
    participant L as Listener
    participant C as Stamp card
    K->>L: a batch: order A, order B, order C, …
    L->>C: stamp A
    L->>C: stamp B
    L->>C: stamp C
    Note over L: power cut
    Note over K: the bookmark did not move
    L->>K: (restart) where was I?
    K->>L: the same batch: order A, order B, order C, …
    L->>C: stamp A, again
```

The listener does the work first and moves the bookmark **afterwards**. To be fast, Spring moves it once for
the whole batch, not for each record. A crash before that moment, and the work is done but not remembered.

"Then move the bookmark first!" Let us think it through:

| | Bookmark first, then work | Work first, then bookmark |
|---|---|---|
| Crash in between | The order is **lost** | The order is done **twice** |
| Name | At most once | **At least once** |
| Good for | Measurements where one more or less is fine | Everything that matters |

There is no third column. Two separate systems (Kafka and your card) cannot change at exactly the same
moment. You can only choose which mistake you prefer. A lost order is gone, and nobody notices. A repeated
order can be *recognised*. So for work that matters, people choose at least once, and then make the repetition
harmless.

And crashes are not the only source. The till may send the same order twice, because its network failed and it
tried again. In chapter 6 you will see a third one.

## 5.4 Idempotent: pressing the elevator button

In L02 you met the word **idempotent**: doing it twice has the same effect as doing it once. We cannot stop the
message from coming twice. We *can* make the second time do nothing.

For that we need to recognise an order. By what?

| Candidate | Good? |
|---|---|
| Partition and offset | No. If the *till* sends the order twice, the two copies have different offsets |
| The customer | No. Mia may really buy two lattes |
| The whole text | Fragile. The same order with one more space looks like a new one |
| **The order number** | Yes. The business gave it to this one order, and it never changes |

**First attempt: remember it in memory.** A field, and three lines before the stamp:

```java
private final Set<String> seen = ConcurrentHashMap.newKeySet();
```

```java
if (!seen.add(order.orderId())) {
    return;
}
card.stamp(order);
```

Short and elegant. `add` returns `false` if the number was already there.

<details>
<summary><b>Find the two bugs.</b> Hint: one needs a power cut, the other needs a full disk.</summary>

**Bug 1, the power cut.** `seen` lives in memory. After a crash it is empty, and the orders are stamped again.
The very situation we are fighting!

**Bug 2, the full disk.** Follow the steps if `card.stamp` throws: the number is already in `seen`. The error
handler retries. Now `add` returns `false`, the method returns happily, and the stamp is **lost for ever**. We
marked the order as done before it was done. Mark only *after* the work has succeeded.
</details>

In the exercise, memory is allowed, to keep it small. But you must avoid bug 2 there, and the work of the bank
is not a stamp: it is a message that you *send*. When exactly has a send succeeded? (Chapter 3, section 3.3.)

## 5.5 The proper way: one place, one moment

The memory of "done" and the work itself must not be able to disagree. So put them **in the same place, in the
same write**. Look at the card: the order number is already on it!

Add this method to `StampCard`:

```java
boolean hasStampFor(OrderPlaced order) {
    try {
        return Files.exists(file) && Files.readAllLines(file).contains(order.customer() + " " + order.orderId());
    } catch (IOException e) {
        throw new UncheckedIOException(e);
    }
}
```

And in the listener, before the stamp, and without `seen`:

```java
if (card.hasStampFor(order)) {
    log.info("{} already has its stamp, ignored", order.orderId());
    return;
}
```

Delete `build/stamps.txt` and repeat the crash with a new group name. After the restart the log says:

```
read partition 2 offset 0: {"orderId":"ORD-4","customer":"zoe","drink":"latte"}
ORD-4 already has its stamp, ignored
read partition 1 offset 0: {"orderId":"ORD-1","customer":"mia","drink":"latte"}
ORD-1 already has its stamp, ignored
read partition 1 offset 1: {"orderId":"ORD-3","customer":"mia","drink":"latte"}
ORD-3 already has its stamp, ignored
read partition 1 offset 2: {"orderId":"ORD-6","customer":"mia","drink":"latte"}
```

Every order is on the card once, power cut or not. The messages still came twice. It just did not matter.

With a database it is the same idea, with better tools: a table with a **unique** column for the order number,
and the number is saved in the **same transaction** as the work. Either both are there, or neither.

```sql
create table processed_order (order_id text primary key);

insert into processed_order (order_id) values ('ORD-1') on conflict do nothing;
-- "1 row" : new, do the work in this same transaction
-- "0 rows": seen before, do nothing
```

You will build that version later, in LedgerFlow.

## 5.6 "But Kafka has exactly-once!"

You will hear this in interviews. It is half true. Kafka has transactions, and with them "read from a topic,
write to a topic, move the bookmark" happens completely or not at all. But only **inside Kafka**. A database, an
e-mail or a stamp card are outside, and for those the answer stays: at least once, plus an idempotent
consumer.

A good answer in one breath: *"Delivery is at least once, so I make the effect idempotent. I use the business
id with a unique constraint, in the same transaction as the work."*

## Say it in your own words

1. In which order do the work and the commit happen, and what follows from it? (5.3)
2. Why is "at most once" wrong for payments? (5.3)
3. Why is the offset a bad way to recognise a duplicate? (5.4)
4. Why must "done" be written after the work, or together with it? (5.4, 5.5)
5. What does Kafka's exactly-once *not* cover? (5.6)

You can now do **step 6** of [EXERCISE.md](../EXERCISE.md).

Next: [Chapter 6, more hands, and tests](06-more-hands-and-tests.md)
