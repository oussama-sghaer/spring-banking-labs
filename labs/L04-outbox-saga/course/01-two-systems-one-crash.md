# Chapter 1: Two systems, one crash

> 45 minutes. You need L03 (Kafka). You will cut the power twice, and each time something different breaks.

## 1.1 The party order

The café now sells birthday parties. Mia orders one, and two other companies have to help: a **bakery** makes
the cake, and a **courier** brings it. They read their work from Kafka. So for each party the café does two
things:

1. Save the party in its own database.
2. Send a message to the bakery: "please bake".

Two lines of code. What could go wrong?

## 1.2 First, what is a transaction?

You will need this word in every chapter, so let us be precise. A **database transaction** is a group of changes
with one promise: **all of them, or none of them.**

```sql
begin;
insert into party …;
insert into invoice …;
commit;        -- now, and only now, both exist for everybody
```

Before `commit`, nobody else can see the changes. If the power goes off before it, the database throws them away
when it starts again. If *you* change your mind, you say `rollback`.

In Spring you do not write `begin` and `commit`. You write **`@Transactional`** on a method:

| What happens in the method | What Spring does |
|---|---|
| It returns normally | `commit` |
| It throws a `RuntimeException` | `rollback` |
| It throws a *checked* exception, such as `IOException` | **`commit`!** A surprise for many people |

And one trap that costs everybody an afternoon once. Spring puts a wrapper around your object, and the wrapper
opens the transaction. If a method calls another method **of the same class**, the call does not pass through
the wrapper, and `@Transactional` on the second method does nothing.

Now the important sentence of this chapter: **a transaction belongs to one database.** Kafka is not in it.

## 1.3 Build the café

**Set up the playground.** Create the package `io.github.oussamasghaer.labs.l04.cafe` in this lab's
`src/main/java`. In `build.gradle.kts` (this is also step 1 of the exercise):

```kotlin
implementation("org.springframework.boot:spring-boot-starter-jdbc")
implementation("org.springframework.boot:spring-boot-starter-flyway")
implementation("org.flywaydb:flyway-database-postgresql")
runtimeOnly("org.postgresql:postgresql")
implementation("org.springframework.boot:spring-boot-starter-kafka")
implementation("org.springframework.boot:spring-boot-starter-json")
```

`src/main/resources/application.yml`:

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5433/transfers
    username: lab
    password: lab-local
  kafka:
    bootstrap-servers: localhost:9092
    consumer:
      group-id: cafe
      auto-offset-reset: earliest
    producer:
      acks: all
```

`src/main/resources/db/migration/V1__party.sql`. **Flyway** runs these files once, in order, when the app starts:

```sql
create table party (
    id         text        primary key,
    customer   text        not null,
    cake       text        not null,
    state      text        not null,
    changed_at timestamptz not null default now()
);
```

Four small classes:

```java
// Command.java
record Command(String commandId, String partyId, String type, String detail) {

    static Command of(String partyId, String type, String detail) {
        return new Command(UUID.randomUUID().toString(), partyId, type, detail);
    }
}
```

```java
// CafeTopics.java
@Configuration
class CafeTopics {

    @Bean
    NewTopic commands() {
        return TopicBuilder.name("partners.commands").partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic answers() {
        return TopicBuilder.name("partners.answers").partitions(3).replicas(1).build();
    }
}
```

```java
// PowerCut.java
@Component
class PowerCut {

    private final String place;

    PowerCut(@Value("${power-cut:nowhere}") String place) {
        this.place = place;
    }

    void at(String here) {
        if (here.equals(place)) {
            Runtime.getRuntime().halt(1);
        }
    }
}
```

```java
// PartyController.java
@RestController
@RequestMapping("/cafe/parties")
class PartyController {

    record NewParty(@NotBlank String customer, @NotBlank String cake) {}

    private final PartyService parties;

    PartyController(PartyService parties) {
        this.parties = parties;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    Map<String, String> order(@Valid @RequestBody NewParty party) {
        return Map.of("partyId", parties.order(party.customer(), party.cake()));
    }

    @GetMapping("/{id}")
    Map<String, String> state(@PathVariable String id) {
        return Map.of("partyId", id, "state", parties.stateOf(id));
    }
}
```

`PowerCut` is the plug from L03, now with a name for each place where we can pull it. And notice the status:
**202 Accepted**, not 201. It means "I have your order and I am working on it". The cake is not baked when we
answer.

Now the interesting class, in the way almost everybody writes it first:

```java
// PartyService.java
@Service
class PartyService {

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final PowerCut powerCut;

    PartyService(JdbcClient jdbc, KafkaTemplate<String, String> kafka, JsonMapper json, PowerCut powerCut) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.json = json;
        this.powerCut = powerCut;
    }

    @Transactional
    public String order(String customer, String cake) {
        String id = UUID.randomUUID().toString();
        jdbc.sql("insert into party (id, customer, cake, state) values (:id, :customer, :cake, 'CAKE_REQUESTED')")
                .param("id", id).param("customer", customer).param("cake", cake).update();
        kafka.send("partners.commands", id, json.writeValueAsString(Command.of(id, "BAKE", cake))).join();
        powerCut.at("between");
        return id;
    }

    String stateOf(String id) {
        return jdbc.sql("select state from party where id = :id").param("id", id)
                .query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
```

In Git Bash, start the helpers in this lab's folder, and define two shortcuts (again in each new terminal):

```bash
cd labs/L04-outbox-saga
docker compose up -d
export MSYS_NO_PATHCONV=1
k() { local tool=$1; shift; docker compose exec -T kafka /opt/kafka/bin/$tool.sh --bootstrap-server localhost:9092 "$@"; }
db() { docker compose exec -T postgres psql -U lab -d transfers -c "$1"; }
```

`k` is from L03. `db "select …"` asks the database. In another terminal, start the app from the root of the
repository, and order a party:

```bash
./gradlew :L04-outbox-saga:bootRun
```

```bash
curl -s -X POST localhost:8080/cafe/parties -H 'Content-Type: application/json' \
  -d '{"customer":"mia","cake":"chocolate"}'
```

It works: one row in `party`, one message in the topic. Ship it? Not yet.

## 1.4 Power cut number one: the lie

Stop the app. Start it with the plug between "send" and "commit":

```bash
./gradlew :L04-outbox-saga:bootRun --args='--power-cut=between'
```

Now order a party for **tom** with a lemon cake.

<details>
<summary><b>Predict first:</b> what is in the database, and what is in Kafka?</summary>

```bash
db "select customer, cake, state from party"
k kafka-console-consumer --topic partners.commands --from-beginning --timeout-ms 8000
```

```
 customer |   cake    |     state
----------+-----------+----------------
 mia      | chocolate | CAKE_REQUESTED
(1 row)

{"commandId":"e4f4…","partyId":"4e64…","type":"BAKE","detail":"chocolate"}
{"commandId":"7f02…","partyId":"e18a…","type":"BAKE","detail":"lemon"}
```

Tom's party does not exist. The transaction was never committed. But the bakery has the message, and is
already baking a lemon cake **for a party that nobody knows**.
</details>

`@Transactional` did its job perfectly. It rolled back the database. It cannot call the message back from
Kafka, just as you cannot call back a letter from the letterbox.

## 1.5 Power cut number two: the silence

"Easy," says a colleague. "Save first. Send when it is really saved." Remove `@Transactional`, so that the
`insert` is committed at once, and move the plug before the send:

```java
public String order(String customer, String cake) {
    String id = UUID.randomUUID().toString();
    jdbc.sql("insert into party (id, customer, cake, state) values (:id, :customer, :cake, 'CAKE_REQUESTED')")
            .param("id", id).param("customer", customer).param("cake", cake).update();
    powerCut.at("between");
    kafka.send("partners.commands", id, json.writeValueAsString(Command.of(id, "BAKE", cake))).join();
    return id;
}
```

Start it with the power cut again, and order a party for **zoe** with a cheesecake:

```
 customer |    cake    |     state
----------+------------+----------------
 mia      | chocolate  | CAKE_REQUESTED
 zoe      | cheesecake | CAKE_REQUESTED
(2 rows)

{"commandId":"e4f4…","partyId":"4e64…","type":"BAKE","detail":"chocolate"}
{"commandId":"7f02…","partyId":"e18a…","type":"BAKE","detail":"lemon"}
```

Now Zoe has a party in the database, and the bakery never heard of it. No error, no red line. Twenty children
are waiting for a cake.

## 1.6 The dual-write problem

You have just seen both faces of the **dual-write problem**: you change two systems, and they have no
transaction in common.

| Order | A crash in between gives |
|---|---|
| Send, then commit | **A lie**: a message about something that never happened |
| Commit, then send | **Silence**: something happened, and nobody was told |

And it does not need a power cut. A new deployment, a full memory or a short network problem in that moment is
enough. If you take a million orders a year, "very rare" means "every week".

<details>
<summary><b>Think:</b> can you catch the exception and repair it?</summary>

Try it in your head: `try { send } catch { delete the party }`. And if the power goes off before the `catch`?
Dead code cannot repair anything. Every repair step is only one more step that can be interrupted.
</details>

**"Is there no transaction over both?"** There is: *two-phase commit*, also called XA. A coordinator asks each
system "can you commit?", waits for every yes, and then says "commit". It is slow. Everybody waits for the
weakest one, and holds locks while waiting. And Kafka does not take part in XA. So modern systems use another
idea, and it is so simple that you may be a little angry that you did not think of it. Next chapter.

## Say it in your own words

1. What does `@Transactional` do when the method throws a `RuntimeException`? And an `IOException`? (1.2)
2. Why does `@Transactional` not protect the Kafka message? (1.4)
3. What are the two faces of the dual-write problem? (1.6)
4. Why does a `catch` block not solve it? (1.6)

Next: [Chapter 2, the outbox](02-the-outbox.md)
