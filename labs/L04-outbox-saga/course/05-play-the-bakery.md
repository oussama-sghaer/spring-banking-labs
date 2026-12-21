# Chapter 5: Play the bakery

> 60 minutes. You write the conductor. Then you become the bakery and the courier, and try to confuse it.

## 5.1 The conductor's checklist

For every answer that arrives, the conductor does the same four things, **in one transaction**:

1. Have I handled this answer before? Then stop.
2. In which state is the party, and does this answer make sense now?
3. Write the new state.
4. Write the next command into the outbox.

```mermaid
sequenceDiagram
    participant K as partners.answers
    participant S as PartySaga
    participant D as Database
    K->>S: BAKE, ok
    rect rgb(235, 245, 255)
    note over S,D: one transaction
    S->>D: remember this commandId
    S->>D: state: COURIER_REQUESTED
    S->>D: outbox: DELIVER
    end
    S-->>K: move the bookmark
```

Everything you learned is in this picture. The outbox makes step 4 safe. If the power goes off before the
bookmark moves, Kafka delivers the answer again, and step 1 catches it.

## 5.2 The code

`src/main/resources/db/migration/V3__handled_answer.sql`:

```sql
create table handled_answer (command_id text primary key);
```

```java
// Answer.java
record Answer(String commandId, String partyId, String type, boolean ok) {}
```

```java
// PartySaga.java
@Component
class PartySaga {

    private static final Logger log = LoggerFactory.getLogger(PartySaga.class);

    private final JdbcClient jdbc;
    private final Outbox outbox;
    private final JsonMapper json;

    PartySaga(JdbcClient jdbc, Outbox outbox, JsonMapper json) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.json = json;
    }

    @KafkaListener(topics = "partners.answers")
    @Transactional
    public void onAnswer(String text) {
        Answer answer = json.readValue(text, Answer.class);
        if (!isNew(answer)) {
            log.info("answer to {} was already handled, ignored", answer.commandId());
            return;
        }
        switch (answer.type()) {
            case "BAKE" -> onBakery(answer);
            case "DELIVER" -> onCourier(answer);
            default -> throw new IllegalArgumentException("Unknown answer type " + answer.type());
        }
    }

    private void onBakery(Answer answer) {
        if (!answer.ok()) {
            move(answer.partyId(), "CAKE_REQUESTED", "DECLINED");
            return;
        }
        move(answer.partyId(), "CAKE_REQUESTED", "COURIER_REQUESTED");
        outbox.add("partners.commands", answer.partyId(), Command.of(answer.partyId(), "DELIVER", "the cake"));
    }

    private void onCourier(Answer answer) {
        if (!answer.ok()) {
            throw new UnsupportedOperationException("Your turn: section 5.5");
        }
        move(answer.partyId(), "COURIER_REQUESTED", "CONFIRMED");
    }

    private boolean isNew(Answer answer) {
        return jdbc.sql("insert into handled_answer (command_id) values (:id) on conflict do nothing")
                .param("id", answer.commandId()).update() == 1;
    }

    private void move(String partyId, String from, String to) {
        int rows = jdbc.sql("update party set state = :to, changed_at = now() where id = :id and state = :from")
                .param("to", to).param("id", partyId).param("from", from).update();
        if (rows == 0) {
            throw new IllegalStateException("Party " + partyId + " is not in state " + from);
        }
        log.info("party {}: {} -> {}", partyId, from, to);
    }
}
```

Two lines deserve a second look.

**`on conflict do nothing`.** `command_id` is a primary key, so the database itself refuses the second copy. The
number of rows tells us what happened: 1 means "new", 0 means "seen before". This is the promise from L03,
section 5.5, now real: the memory of the answer and the work are in the *same transaction*.

**`where id = :id and state = :from`.** We do not first read the state, then think, then write. We say: "move from
A to B, *if* it is still in A". The database does it in one step. If two answers arrive at the same moment, one
of them finds 0 rows.

<details>
<summary><b>Think:</b> why do we need both? Is the first check not enough?</summary>

They protect against different things. `handled_answer` stops the **same** answer coming twice. The state check
stops a **wrong** answer: one that comes too late, or does not belong to this step. The first one is normal and
silent. The second one should never happen, so it is loud.
</details>

## 5.3 You are the bakery

Start the app, and order a party, as in chapter 1. Copy the `partyId` from the answer, and look at your work as the
bakery:

```bash
PARTY=paste-the-party-id
k kafka-console-consumer --topic partners.commands --from-beginning --timeout-ms 8000 | grep $PARTY
```

(Without `grep` you see every party so far. And the newest is not always the last line: there are three
partitions.) Copy the `commandId`:

```bash
CMD=paste-the-command-id
```

Now answer:

```bash
echo "$PARTY:{\"commandId\":\"$CMD\",\"partyId\":\"$PARTY\",\"type\":\"BAKE\",\"ok\":true}" |
  k kafka-console-producer --topic partners.answers \
    --reader-property parse.key=true --reader-property key.separator=:
curl -s localhost:8080/cafe/parties/$PARTY
```

```
{"state":"COURIER_REQUESTED","partyId":"1cf7…"}
```

Read the commands again. There is a new one, `DELIVER`, with a new `commandId`. Now you are the courier. Set `CMD`
to the new id, and send the same line with `"type":"DELIVER"`:

```
{"state":"CONFIRMED","partyId":"1cf7…"}
```

You just ran a saga over three companies, with your own hands. In the exercise the checks do what you did now:
they read your commands and play the accounts service.

## 5.4 Be a difficult partner

Order a new party for each experiment, and **predict before you press Enter**.

| Do this | What must happen |
|---|---|
| Send the same `BAKE` answer **twice** | One `DELIVER` command, not two |
| Send the courier's answer **before** the bakery's | The party must not be confirmed |
| Stop the app, send the answer, start the app | The answer is not lost |
| Answer the bakery with `"ok":false` | `DECLINED`, and no `DELIVER` |

The first one, in the log:

```
PartySaga : answer to ff75… was already handled, ignored
```

<details>
<summary><b>The second one</b>, and why it looks so dramatic</summary>

```
Backoff … currentAttempts=10, maxAttempts=9 … exhausted for partners.answers-1@2
Caused by: java.lang.IllegalStateException: Party f134… is not in state COURIER_REQUESTED
```

The exception rolls everything back, also the row in `handled_answer`. Then Spring Kafka tries again: 10
attempts, as you saw in L03, and then it gives up and skips the message. The party is safe, but the answer is
gone. For a real system you would add the dead-letter topic from L03. An answer that arrives at the wrong moment
is something a person wants to see.
</details>

## 5.5 Your turn: undo the cake

The courier says no. Send it, and you get `Your turn: section 5.5`. Build the last three arrows of the diagram:

1. The courier says no: new state, and the command `CANCEL_CAKE`.
2. The bakery confirms the cancellation: `CANCELLED`.
3. The bakery refuses: `NEEDS_HELP`.

Then test it as the partner, with all the tricks of 5.4. When it works, you have done the hardest part of the
exercise once already.

One question to think about: the detail of the `CANCEL_CAKE` command. What does the bakery need to know, so that
it can do it safely **twice**?

## 5.6 Parties that fall asleep

There is one failure that no exception will show you: **the courier never answers.** No error, no message,
nothing. The party stays in `COURIER_REQUESTED` for ever.

You find those with a question to the database, because the state is written down:

```sql
select id, state, changed_at from party
where state not in ('CONFIRMED', 'DECLINED', 'CANCELLED')
  and changed_at < now() - interval '10 minutes';
```

What then? Ask again (the partner is idempotent, isn't it?), or give up and compensate.

<details>
<summary><b>Predict first:</b> after ten minutes you give up and cancel the cake. One second later the courier says yes. What happens in our code?</summary>

The answer looks for a party in `COURIER_REQUESTED`, but it is in `CANCELLING_CAKE` now. `move` finds 0 rows and
throws. The party stays correct. But somewhere a driver is on the way for nothing, and somebody has to tell
them. **A timeout never means "it did not happen". It means "I do not know".** Tattoo this on your arm before you
work with payments.
</details>

## 5.7 Common mistakes

- **Sending the next command directly to Kafka** from the listener. That is chapter 1 again, in the middle of the
  saga.
- **Keeping the state in memory.** After a restart nobody knows which cakes are half ordered.
- **No memory of answers.** Two `BAKE` answers send two couriers. At a bank: money from nowhere.
- **A compensation that can only run once.** It will run twice, one day.
- **No way to see sleeping sagas.** You will hear about them from the customers.

## Say it in your own words

1. Which three writes belong in one transaction when an answer arrives? (5.1)
2. What does `on conflict do nothing` tell us, and how? (5.2)
3. What is the difference between a repeated answer and a wrong answer? (5.2)
4. Why is a timeout not the same as a "no"? (5.6)

Now clean up as described in [COURSE.md](../COURSE.md), and finish **steps 5 and 6** and the measurements of
[EXERCISE.md](../EXERCISE.md). For the measurements you need an accounts simulator: it is you in section 5.3, as
a program.
