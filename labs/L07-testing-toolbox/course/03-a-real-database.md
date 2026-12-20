# Chapter 3: A real database, please

> 45 minutes. Docker Desktop must be running. Continue in your two `cafe` packages.

## 3.1 The stunt double that cannot swim

Starting a real database for a test sounds heavy. So for years people used **H2**: a small database written in
Java, which lives in memory and starts in a moment. It even has a "PostgreSQL mode".

Let us give both the same small job, in one transaction: create a table `menu` with a unique name, insert
`latte`, insert `latte` again and catch the error, then insert `mocha`.

<details>
<summary><b>Predict first:</b> the second <code>latte</code> fails, and we catch the exception. Does <code>mocha</code> get in?</summary>

| | H2, "PostgreSQL mode" | PostgreSQL 18 |
|---|---|---|
| Second `latte` | Error | Error |
| `mocha` | **Works.** 2 rows | **Fails**: `current transaction is aborted, commands ignored until end of transaction block` |

In PostgreSQL, one error spoils the whole transaction. H2 is more relaxed. So "insert, and if it already exists,
catch the error and go on" is green with H2, and it breaks in production.
</details>

H2 is like a stunt double who looks like the actor, but cannot swim. You find out in the scene with the lake.
The rule: **test with the same database, in the same version, as production.**

## 3.2 Testcontainers: a database for the length of a test

**Testcontainers** is a Java library that starts a Docker container from your test, waits until it is ready,
tells you its address, and removes it afterwards. No installation, no "it works on my machine", no old data
from yesterday.

This lab already contains the base class that does it. Open
[PostgresTestBase.java](../checks/io/github/oussamasghaer/labs/l07/checks/PostgresTestBase.java). It has only
three interesting parts:

| Part | Why |
|---|---|
| `new PostgreSQLContainer("postgres:18.7-alpine")` | Exactly that version. Never `latest` |
| `static { POSTGRES.start(); }` | Static: started once, and shared by every test class that extends this one |
| `@DynamicPropertySource` | The container gets a random free port. This method tells Spring the address, at the last moment |

Who stops it? Nobody in the code. A small helper container called **Ryuk** watches your Java process and
removes everything when the process ends, even after a crash.

## 3.3 The table and the repository

Add to `build.gradle.kts` (the first lines are also step 1 of the exercise):

```kotlin
implementation("org.springframework.boot:spring-boot-starter-jdbc")
implementation("org.springframework.boot:spring-boot-starter-flyway")
implementation("org.flywaydb:flyway-database-postgresql")
runtimeOnly("org.postgresql:postgresql")
testImplementation("org.springframework.boot:spring-boot-starter-jdbc-test")
```

**Flyway** creates the tables. It runs the SQL files in `src/main/resources/db/migration` in the order of their
version numbers, and remembers which ones it has already run. Create `V1__coffee.sql` there (two underscores):

```sql
create table coffee (
    id          bigint generated always as identity primary key,
    customer    text        not null,
    price_cents bigint      not null check (price_cents >= 0),
    sold_at     timestamptz not null
);
```

The repository answers the question that chapter 2 only wrote down:

```java
// CoffeeRepository.java
@Repository
class CoffeeRepository implements CoffeeHistory {

    private final JdbcClient jdbc;

    CoffeeRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void save(String customer, long priceCents, Instant soldAt) {
        jdbc.sql("insert into coffee (customer, price_cents, sold_at) values (:customer, :price, :soldAt)")
                .param("customer", customer)
                .param("price", priceCents)
                .param("soldAt", soldAt.atOffset(ZoneOffset.UTC))
                .update();
    }

    @Override
    public int countFor(String customer) {
        return jdbc.sql("select count(*) from coffee where customer = :customer")
                .param("customer", customer)
                .query(Integer.class)
                .single();
    }

    long totalFor(String customer) {
        return jdbc.sql("select sum(price_cents) from coffee where customer = :customer")
                .param("customer", customer)
                .query(Long.class)
                .single();
    }
}
```

Always `:customer` with `.param(…)`, never `"… where customer = '" + customer + "'"`. With the second form, a
customer called `' or '1'='1` is everybody. That is SQL injection.

## 3.4 The test

```java
// CoffeeRepositoryTest.java
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(CoffeeRepository.class)
class CoffeeRepositoryTest extends PostgresTestBase {

    private static final Instant NOW = Instant.parse("2027-01-11T10:00:00Z");

    @Autowired
    private CoffeeRepository coffees;

    @Test
    void should_count_only_the_coffees_of_this_customer() {
        coffees.save("mia", 400, NOW);
        coffees.save("mia", 400, NOW);
        coffees.save("tom", 400, NOW);

        assertThat(coffees.countFor("mia")).isEqualTo(2);
    }

    @Test
    void should_start_every_test_with_an_empty_table() {
        assertThat(coffees.countFor("mia")).isZero();
    }

    @Test
    void should_have_a_total_of_zero_for_a_new_customer() {
        assertThat(coffees.totalFor("nobody")).isZero();
    }
}
```

| Annotation | Meaning |
|---|---|
| `@JdbcTest` | Start only the database part of Spring: no web server, no controllers. This is a **slice** |
| `@AutoConfigureTestDatabase(replace = NONE)` | "Keep *my* database, do not swap in an embedded one such as H2" |
| `@Import` | A slice does not look for your `@Repository` classes. Name the one you need |

We removed the second annotation as a test, and everything stayed green: this Spring Boot version notices that the
database comes from the test itself, and leaves it alone. Older versions did not. Keep the line. It says clearly
what you want, and you will meet it in many projects.

<details>
<summary><b>Predict first:</b> the first test saves two coffees for Mia. Why does the second test find none?</summary>

`@JdbcTest` puts every test in a transaction and **rolls it back** at the end. The coffees were never really
saved. So the tests cannot disturb each other, and their order does not matter.

Be careful, this is only true for this kind of test. The scenarios in chapter 4 call the app over HTTP. The app
has its own transactions, and they are really committed.
</details>

## 3.5 The bug that only a real database shows

Run it. Two tests are green, and the third is red:

```
TypeMismatchDataAccessException: Result value is null but no null value expected
```

In SQL, the `sum` of *no rows* is not 0. It is `null`: "I do not know". (`count` is different: it gives 0.) Every
new customer would have crashed the app.

Would the unit test with Mockito have found it? No. The actor says `0`, because you wrote `0` in the script.
**The mock was as wrong as you were.** The fix is in the SQL:

```sql
select coalesce(sum(price_cents), 0) from coffee where customer = :customer
```

`coalesce` returns the first value that is not `null`. Change it, and run again: green.

## 3.6 What to test here, and what not

| Test it with the real database | Do not |
|---|---|
| Your own SQL: `where`, `sum`, `group by`, dates | That `insert` works at all |
| No rows, one row, the edges of a time range | Every rule of the service again |
| Constraints: what happens with a negative price? | |
| That the migration runs | |

One edge needs special care: **days**. "Coffees of today" means from 00:00 *included* until 00:00 tomorrow *not
included*. And today in which time zone? At 23:30 in London it is already tomorrow in Tunis. Choose one zone,
write it down, and test one second before and exactly at midnight.

**Your turn, without a solution:** write `countOn(String customer, LocalDate day)` for the café, with a test for
both sides of midnight. Write the test first.

## 3.7 When it does not start

| Message | Reason |
|---|---|
| `Could not find a valid Docker environment` | Docker Desktop is not running |
| The first run takes very long | Docker downloads the image. Only once |
| `relation "coffee" does not exist` | Flyway did not run: look at the file name and the folder |
| `Found more than one migration with version 1` | Two files start with `V1__` |
| `Failed to replace DataSource with an embedded database` | An older Spring Boot, and `replace = NONE` is missing |

## Say it in your own words

1. Give one example where H2 says yes and PostgreSQL says no. (3.1)
2. Why does the test base class need `@DynamicPropertySource`? (3.2)
3. How does `@JdbcTest` keep the tests apart from each other? (3.4)
4. Why could Mockito not find the `null` bug? (3.5)

You can now do **steps 3 to 5** of [EXERCISE.md](../EXERCISE.md). Take the `cafe` packages and `V1__coffee.sql`
out first: two files with version 1 are an error for Flyway.

Next: [Chapter 4, scenarios that the owner can read](04-scenarios-with-cucumber.md)
