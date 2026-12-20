# Chapter 4: Messages that hurt

> 45 minutes. You will break your listener with one line of text, and watch what Kafka really does.

## 4.1 Two lattes please

Somebody at the new self-service screen made a mistake. Instead of JSON, it sends plain text. Put that line in
the topic, with a good order behind it (the `k` helper is from chapter 2):

```bash
k kafka-console-producer --topic orders.placed \
  --reader-property parse.key=true --reader-property key.separator=: <<'EOF'
tom:two lattes please
tom:{"orderId":"ORD-7","customer":"tom","drink":"mocha"}
EOF
```

<details>
<summary><b>Predict first:</b> the listener throws on the first line. Does Tom ever get the stamp for ORD-7?</summary>

Think about the loop in chapter 3. The method throws, so the bookmark does not move. What should happen next:
try again? For how long? Choose an answer, then run the app and look.
</details>

```bash
./gradlew :L03-kafka:bootRun
```

```
15:15:26.565  read partition 0 offset 2: two lattes please
15:15:26.942  read partition 0 offset 2: two lattes please
15:15:27.452  read partition 0 offset 2: two lattes please
15:15:27.966  read partition 0 offset 2: two lattes please
      … five more times, every half second …
15:15:31.045  read partition 0 offset 2: two lattes please
```

Then one `ERROR` with a long stack trace, and after it Tom's mocha is read. This is Spring Kafka's default:
**10 attempts, and then the message is logged and skipped.**

Two things are wrong with that for us:

1. **Nine attempts were pointless.** `two lattes please` will not turn into JSON if we wait. Everybody behind
   it in the partition waited more than four seconds.
2. **The message is out of sight.** There is a line in a log file, and nothing that a person can repair. The
   text is still in the topic, but the bookmark has passed it, and nobody will look there again. If it was an
   order of €200, good luck.

A message that can never be processed is called a **poison message**. Loops written by hand are often worse:
they retry for ever, and *one* bad line stops the whole partition. Everything behind it waits. That is the
classic 3 a.m. phone call.

## 4.2 Three kinds of trouble

Before you write any error handling, ask: **would it work if I tried again?**

| Kind | Example | Try again? | What to do |
|---|---|---|---|
| **Temporary** | The database is restarting | Yes | Wait a little, retry a few times |
| **Poison** | Not JSON at all | Never helps | Put it aside for a person |
| **Business "no"** | The JSON is perfect, but the drink is sold out | Never helps | It is a normal answer. Tell the world |

Most beginners' mistakes are a mix-up of two lines in this table.

## 4.3 The box for unreadable orders

At the till, a note that nobody can read goes in a box under the counter. Work continues, and somebody looks in
the box in the evening. In Kafka the box is another topic, the **dead-letter topic** (DLT).

```java
// CafeErrors.java
@Configuration
class CafeErrors {

    @Bean
    DefaultErrorHandler errorHandler(KafkaTemplate<String, String> kafka) {
        var box = new DeadLetterPublishingRecoverer(kafka,
                (message, error) -> new TopicPartition("orders.unreadable", -1));
        var handler = new DefaultErrorHandler(box, new FixedBackOff(1000L, 2L));
        handler.addNotRetryableExceptions(JacksonException.class);
        return handler;
    }
}
```

| Part | Meaning |
|---|---|
| `FixedBackOff(1000L, 2L)` | Wait 1 second between attempts, and retry at most 2 times. So 3 attempts in total |
| `DeadLetterPublishingRecoverer` | What to do when we give up: publish the record to another topic |
| The lambda | *Which* topic. `-1` means "any partition, you choose" |
| `addNotRetryableExceptions` | For these errors, do not even retry. Straight into the box |

(`JacksonException` is in `tools.jackson.core`.)

Spring Boot finds this bean and gives it to every `@KafkaListener`. Your listener does not change. Notice that
it still has no `try/catch`: it **must** let the exception fly, or the handler never hears about it.

Your bookmark has already passed the bad line, so read again from the beginning with a new group:

```bash
./gradlew :L03-kafka:bootRun --args='--spring.kafka.consumer.group-id=box'
```

```
15:15:27.079  read partition 0 offset 2: two lattes please
15:15:27.471  read partition 0 offset 3: {"orderId":"ORD-7","customer":"tom","drink":"mocha"}
```

One attempt, and 0.4 seconds later Tom's mocha. Now open the box:

```bash
k kafka-console-consumer --topic orders.unreadable --from-beginning --timeout-ms 8000 \
  --formatter-property print.key=true
```

```
tom	two lattes please
```

The original text, unchanged, with its key. Look at the same record in Kafka UI, in its *headers*. Spring added
the reason: the exception (`Unrecognized token 'two'`), the original topic, partition and offset, and the
group. That is everything a person needs on Monday morning.

**Try it:** remove the `addNotRetryableExceptions` line and use another group name. You see three attempts,
about one second apart.

## 4.4 What is the box called?

We named it ourselves. If you leave out the lambda, Spring Kafka 4 uses the original name plus **`-dlt`**: we
tried it, and got `orders.placed-dlt`. In Spring Kafka 3 it was **`.DLT`**, and many tutorials still say so.
People then watch the wrong, empty topic and believe that there are no errors.

So write the name in the code, and do not rely on the default. The bank's contract asks for a specific name,
which is *not* the default one. Read it carefully.

## 4.5 A "no" is not an error

A new order arrives: `{"orderId":"ORD-8","customer":"zoe","drink":"beer"}`. The café does not sell beer.

<details>
<summary><b>Predict first:</b> does this belong in the box for unreadable orders?</summary>

No. We can read it perfectly, and nothing is broken. We say "no", and that is a fact which other services want
to know: the screen must tell Zoe, and the till must not charge. So it is an **event**, such as
`orders.refused` with the order number and the reason.

The box is for our own staff. If you fill it with thousands of normal refusals, nobody will notice the one
message that really is broken.
</details>

| | Dead-letter topic | Refusal event |
|---|---|---|
| Means | "We could not even read this" | "We read it, and the answer is no" |
| Audience | Our own team | Other services, in the end the customer |
| In the code | An exception flies out, the handler acts | A normal `if`, and a normal `send` |
| A healthy number | 0 | More than 0, every day |

**Your turn, without a solution:** make the café refuse beer. You have seen every piece you need, in the
`Till`. Which key will you give the refusal, and who benefits from that choice?

## 4.6 Common mistakes

- **Catching the exception in the listener and only logging it.** The handler believes that all is well, and
  the order is lost. If you catch it, you own it.
- **Retrying for ever.** One bad line stops the partition.
- **Never retrying.** The database restarts for five seconds, and 300 good orders land in the box.
- **A box that nobody opens.** A dead-letter topic without an alarm is a bin. Set an alert on "more than 0".

## Say it in your own words

1. What does Spring Kafka do by default with a message that always fails? (4.1)
2. What is the one question that tells you whether to retry? (4.2)
3. Why must the listener not catch the exception itself? (4.3)
4. A payment has a negative amount. Dead-letter topic or refusal event? Why? (4.5)

You can now do **steps 4 and 5** of [EXERCISE.md](../EXERCISE.md), without the `cafe` package in `src`.

Next: [Chapter 5, the order that came twice](05-the-order-that-came-twice.md)
