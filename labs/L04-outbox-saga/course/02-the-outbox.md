# Chapter 2: The outbox

> 30 minutes. One new table, and the lie of chapter 1 becomes impossible.

## 2.1 The tray on the desk

Think of an old office. You do not run to the post office for each letter. You put it in the **out-tray** on
your desk. Later somebody comes, takes everything from the tray, and brings it to the post.

The trick is where the tray stands: **on the same desk as your work**. In our words: it is a table **in the same
database**.

| | Chapter 1 | Now |
|---|---|---|
| Save the party | Database | Database |
| Tell the bakery | Kafka | **A row in the database** |
| Protected by one transaction? | No | **Yes** |

One database, one transaction, one promise: both rows, or none. The dual write is gone, because there is only
one write. Sending the row to Kafka becomes a separate job, which can be repeated until it works.

```mermaid
flowchart LR
    subgraph TX["one transaction"]
        P[("party")]
        O[("outbox_message")]
    end
    S[PartyService] --> P
    S --> O
    O -. "later (chapter 3)" .-> R[Relay] --> K[("Kafka")]
```

This is the **transactional outbox** pattern.

## 2.2 The table

`src/main/resources/db/migration/V2__outbox_message.sql`:

```sql
create table outbox_message (
    id          bigint generated always as identity primary key,
    topic       text        not null,
    message_key text        not null,
    payload     text        not null,
    created_at  timestamptz not null default now(),
    sent_at     timestamptz
);
```

A new file with a new number, and we do not touch `V1`. Flyway has already run `V1` on your database and stored
its checksum. If you change the old file, the next start fails, and that is good: it protects every other
database where the old version was used.

`sent_at` is empty until the message is really in Kafka. So "what is still to do?" is a simple question:
`where sent_at is null`.

## 2.3 The code

```java
// Outbox.java
@Component
class Outbox {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    Outbox(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    void add(String topic, String key, Object message) {
        jdbc.sql("insert into outbox_message (topic, message_key, payload) values (:topic, :key, :payload)")
                .param("topic", topic)
                .param("key", key)
                .param("payload", json.writeValueAsString(message))
                .update();
    }
}
```

Look at what is **not** there: no `KafkaTemplate`. An outbox that also "quickly sends it already" is not an
outbox. It is chapter 1 with more tables.

And the service becomes shorter. It does not know Kafka any more:

```java
// PartyService.java
@Service
class PartyService {

    private final JdbcClient jdbc;
    private final Outbox outbox;
    private final PowerCut powerCut;

    PartyService(JdbcClient jdbc, Outbox outbox, PowerCut powerCut) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.powerCut = powerCut;
    }

    @Transactional
    public String order(String customer, String cake) {
        String id = UUID.randomUUID().toString();
        jdbc.sql("insert into party (id, customer, cake, state) values (:id, :customer, :cake, 'CAKE_REQUESTED')")
                .param("id", id).param("customer", customer).param("cake", cake).update();
        outbox.add("partners.commands", id, Command.of(id, "BAKE", cake));
        powerCut.at("before-commit");
        return id;
    }

    String stateOf(String id) {
        return jdbc.sql("select state from party where id = :id").param("id", id)
                .query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
```

**How does `Outbox` get into the same transaction?** You pass no connection and no transaction object. Spring
remembers the open transaction *for the current thread*. `JdbcClient` asks for a connection, and gets the one of
the open transaction. That is comfortable, and it has a limit you should remember: if you start a **new thread**
inside the method (`CompletableFuture.runAsync`, `@Async`), that thread is not in the transaction.

## 2.4 Cut the power again

First, clean up the mess of chapter 1:

```bash
db "delete from party"
```

Start with `--power-cut=before-commit`, order a party for **tom**, and look:

```bash
db "select customer, state from party"
db "select id, topic, payload, sent_at from outbox_message"
```

```
 customer | state
----------+-------
(0 rows)

 id | topic | payload | sent_at
----+-------+---------+---------
(0 rows)
```

Nothing, and *nothing* is right. Tom got an error, he can try again, and no bakery is baking a ghost cake. Start
the app without the power cut, and order for **mia**:

```
 customer |     state
----------+----------------
 mia      | CAKE_REQUESTED

 id |       topic       |              payload               | sent_at
----+-------------------+------------------------------------+---------
  2 | partners.commands | {"commandId":"41bb…","type":"BAKE… |
```

<details>
<summary><b>Look closely:</b> the first outbox row has a number higher than 1. Did we lose a message?</summary>

No. The database gives out the numbers of an `identity` column *before* the commit, and it does not take them
back after a crash. So **gaps are normal**. Never write code that waits for "the missing number 1".
</details>

The mail is in the tray. Nobody has taken it to the post yet: `sent_at` is empty. The bakery knows nothing, but
nothing is lost either. That difference is worth a whole chapter.

## 2.5 What the bank does differently

Read the *Tables* part of [EXERCISE.md](../EXERCISE.md). The table has another name and one more column. The
checks look into your tables, so the names matter there.

And there the crash is not a power cut but an **exception**, thrown when a request has a special header.

<details>
<summary><b>Think:</b> is an exception a good replacement for a power cut?</summary>

For *this* question, yes. Spring rolls back after a `RuntimeException`, and the database rolls back after a
power cut. In both cases nothing may be left. And an exception does not kill the application, so an automatic
test can do it a hundred times.

But such a switch is a dangerous thing. Imagine that somebody finds it in production. That is why the exercise
wants it behind a property which is off by default there.
</details>

## Say it in your own words

1. Why must the outbox table be in the *same* database as the party? (2.1)
2. Why does the `Outbox` class not know Kafka? (2.3)
3. How does the outbox insert get into the transaction of the service? (2.3)
4. Why can the ids in the outbox have gaps? (2.4)

You can now do **steps 1 to 3** of [EXERCISE.md](../EXERCISE.md), or go on with the café. Before you change to
the bank, clean up as described in [COURSE.md](../COURSE.md), "How to use it".

Next: [Chapter 3, the relay](03-the-relay.md)
