# Chapter 3: The relay

> 45 minutes. Somebody has to carry the mail to the post. And of course we will cut the power on the way.

## 3.1 The simplest possible postman

The **relay** is a small job that repeats three steps, for ever:

1. Read the rows that are not sent yet.
2. Send them to Kafka, and wait for the answer.
3. Write `sent_at`.

```java
// OutboxRelay.java
@Component
class OutboxRelay {

    record Mail(long id, String topic, String messageKey, String payload) {}

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final PowerCut powerCut;

    OutboxRelay(JdbcClient jdbc, KafkaTemplate<String, String> kafka, PowerCut powerCut) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.powerCut = powerCut;
    }

    @Scheduled(fixedDelay = 500)
    @Transactional
    public void carryTheMail() {
        List<Mail> tray = jdbc.sql("""
                select id, topic, message_key, payload from outbox_message
                where sent_at is null order by id limit 50
                for update skip locked""").query(Mail.class).list();
        for (Mail mail : tray) {
            kafka.send(mail.topic(), mail.messageKey(), mail.payload()).join();
            powerCut.at("after-send");
            jdbc.sql("update outbox_message set sent_at = now() where id = :id").param("id", mail.id()).update();
            log.info("sent message {} to {}", mail.id(), mail.topic());
        }
    }
}
```

```java
// CafeScheduling.java
@Configuration
@EnableScheduling
class CafeScheduling {}
```

| Piece | Meaning |
|---|---|
| `@Scheduled(fixedDelay = 500)` | Run again, half a second after the last run has *finished*. Two runs never overlap in one app |
| `@EnableScheduling` | Without it, `@Scheduled` is ignored, and nobody tells you |
| `limit 50` | A small pile per walk. After a long break there may be 100,000 rows |
| `.join()` | Wait for Kafka's yes. Only then is it true that the mail was sent (L03, section 3.3) |
| `for update skip locked` | Section 3.4 |

Start the app. Mia's message from chapter 2 is still in the tray, and it leaves within a second:

```
OutboxRelay : sent message 2 to partners.commands
```

Nobody ordered anything new. The app was restarted, found an old message, and sent it. **That is the point of
the whole pattern**: the work to do is written down, so no crash can make us forget it.

This kind of relay is called a **polling publisher**, because it asks the table again and again.

## 3.2 Kafka takes a day off

Try something that was a catastrophe in chapter 1. Turn Kafka off, and order a party:

```bash
docker compose stop kafka
curl -s -X POST localhost:8080/cafe/parties -H 'Content-Type: application/json' \
  -d '{"customer":"zoe","cake":"cheesecake"}'
```

<details>
<summary><b>Predict first:</b> what does Zoe see? And the bakery?</summary>

Zoe gets her `partyId` at once. She does not notice anything. The message waits in the tray. The log of the app
is full of complaints from the Kafka client, and that is fine.

```bash
docker compose start kafka
```

When we tried it, the message was in Kafka five seconds after the restart. Nobody had to press a button.
</details>

So the café can take orders while Kafka is down. The outbox did not only repair the crash problem. It also
separated two systems that used to fail together.

## 3.3 Power cut number three

There is one more gap in the code. Between "Kafka said yes" and "write `sent_at`", the plug can still be pulled.
Start with `--power-cut=after-send`, and order a party for **tom**, with a carrot cake. The app dies. Start it
again, normally, and read the topic:

```bash
k kafka-console-consumer --topic partners.commands --from-beginning --timeout-ms 8000 | grep carrot
```

<details>
<summary><b>Predict first:</b> how many carrot cakes?</summary>

Two messages:

```
{"commandId":"60ad…","partyId":"1034…","type":"BAKE","detail":"carrot"}
{"commandId":"60ad…","partyId":"1034…","type":"BAKE","detail":"carrot"}
```

The transaction of the relay was rolled back, so `sent_at` stayed empty. The next relay did exactly what it
should: it sent the message.
</details>

Did we only move the problem? Yes, but to a much better place:

| | Chapter 1 | Now |
|---|---|---|
| Message about nothing | Possible | Impossible |
| Message lost | Possible | Impossible |
| Message sent twice | Rare | Possible |

You know the name from L03: **at least once**. And you know the medicine: the receiver must be idempotent. Look
at the two messages. They have the **same `commandId`**, because it was created once, together with the row, and
not at the moment of sending. That is what lets the bakery say: "I know this one already."

<details>
<summary><b>Think:</b> what if the relay created the <code>commandId</code> just before sending?</summary>

Then the two copies have different ids. The bakery cannot know that they are the same command, and bakes twice.
Create the id where the *decision* is made, not where the message is sent.
</details>

## 3.4 Two postmen, one tray

In production you run at least two copies of the app. Both have a relay, and both look into the same tray. Why
does not each message leave twice?

Because of the last line of the query. See it with your own hands, in two terminals. Terminal 1:

```bash
docker compose exec postgres psql -U lab -d transfers
```

```sql
begin;
select id from outbox_message order by id limit 2 for update skip locked;
```

Do **not** commit. Now the same two lines in terminal 2:

```
Terminal 1      Terminal 2
 id              id
----            ----
  2               4
  3               5
```

Terminal 1 has the first two rows and a lock on them. Terminal 2 does not wait and does not get the same ones.
It *skips* what is locked and takes the next. When you type `commit;` in terminal 1, the lock is gone.

| Ending of the query | What a second postman does |
|---|---|
| (nothing) | Takes the same letters. Everything is sent twice |
| `for update` | Waits until the first one is finished. Correct, but one of them only waits |
| `for update skip locked` | Takes other letters. Both work |

**The price:** two postmen can overtake each other. If one party has two messages in the tray at the same time,
postman B may deliver the second before the first. In our saga this cannot hurt: chapter 5 creates the next
command only after the answer to the one before. If you ever need a strict order with several copies, let only
one relay work at a time.

## 3.5 Take out the old paper

The table grows for ever. Sent rows are useful for a few days, to answer "did we really send it?". Then delete
them, with a second small job:

```sql
delete from outbox_message where sent_at < now() - interval '7 days';
```

And watch one number in production: the age of the **oldest** unsent row. If it is two seconds, all is well. If
it is ten minutes, the postman is ill.

## 3.6 The other way: read the diary

Asking the table twice a second is simple, and good enough for a very long time. There is another way. PostgreSQL
writes every change into an internal diary first, the *write-ahead log*. A tool such as **Debezium** reads this
diary and sends each new outbox row to Kafka. This is called **change data capture**, CDC.

| | Polling (this lab) | CDC with Debezium |
|---|---|---|
| Delay | Up to the polling interval | Very small |
| Load on the database | A query, again and again | Little |
| Extra systems to operate | None | Kafka Connect and Debezium |
| Start with this? | **Yes** | When you have a reason |

## Say it in your own words

1. What are the three steps of the relay, and why is their order important? (3.1)
2. What does a customer notice when Kafka is down? (3.2)
3. Why can a message be sent twice, and why is that acceptable? (3.3)
4. What does `skip locked` do, and what is its price? (3.4)

You can now do **step 4** of [EXERCISE.md](../EXERCISE.md).

Next: [Chapter 4, sagas: how to undo a cake](04-how-to-undo-a-cake.md)
