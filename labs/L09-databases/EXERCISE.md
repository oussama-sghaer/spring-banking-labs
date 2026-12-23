# L09 — Databases: Oracle and PL/SQL, SQL Server, MySQL, Flyway vs Liquibase, SQL tuning: exercise

## Goal

Write one small transaction API whose repository passes the same tests on PostgreSQL, MySQL, SQL
Server and Oracle Free, with Flyway migrations per database and one PL/SQL procedure on Oracle.
Then load 1 million transactions, find the slow statement query with `EXPLAIN`, fix it with an
index and record the before/after numbers.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- **RAM** (the checks close each database before starting the next one):

  | Database | Image (checked 2026-12-17) | RAM | First start |
  |---|---|---|---|
  | PostgreSQL | `postgres:18.7-alpine` | 256 MB | 3 s |
  | MySQL | `mysql:9.7.4` | 500–800 MB | 15 s |
  | SQL Server | `mcr.microsoft.com/mssql/server:2025-CU11-ubuntu-24.04` | 2 GB (minimum) | 20–40 s |
  | Oracle Free | `gvenzl/oracle-free:23.26.4-slim-faststart` (image ~5 GB on disk) | 2 GB | 30–60 s |

  Pull the two big images once before the first run: `docker pull gvenzl/oracle-free:23.26.4-slim-faststart`
  and `docker pull mcr.microsoft.com/mssql/server:2025-CU11-ubuntu-24.04`. Close other stacks first.
- **Ports** (compose only; the checks use random ports): PostgreSQL **5438**, MySQL **3306**,
  SQL Server **1433**, Oracle **1521**. `docker compose --profile <db> up -d --wait`, one profile at a time.
- **SQL Server is optional (decided 17 Dec 2026: skipped for now, not on the CV).** It is off by
  default. To try it later: The SQL Server image runs only after you accept Microsoft's
  licence terms (Developer edition: development and test only, not production). Read them on the
  image page https://hub.docker.com/r/microsoft/mssql-server ("License" section). If you accept: create
  `labs/L09-databases/src/test/resources/container-license-acceptance.txt` containing the single line
  `mcr.microsoft.com/mssql/server:2025-CU11-ubuntu-24.04` (that is how Testcontainers records it), and
  start the compose profile with `MSSQL_ACCEPT_EULA=Y`. Then run `-Pdb=sqlserver`. Oracle Free is used under Oracle's Free Use Terms (shown on
  https://www.oracle.com/database/free/): read them too.
- Run the checks one database at a time: `./gradlew :L09-databases:test -Pdb=postgres` (then `mysql`,
  `oracle`). Without `-Pdb` those three run one after the other (several minutes); SQL Server never runs
  unless you ask for it with `-Pdb=sqlserver`.
  23 checks: 5 shared per database (20), 1 PL/SQL, 2 `EXPLAIN`.

## The contract

**HTTP** (amounts in cents, signed: credit > 0; instants in UTC ISO-8601)

| Call | Answer |
|---|---|
| `POST /api/v1/transactions` body `{"transactionId","accountId","bookedAt","amountMinor","currency","description"}` | `201`; same `transactionId` again → `409` |
| `GET /api/v1/accounts/{accountId}/transactions?from=&to=&page=&size=` | `200 {"items":[...same fields...],"page","size"}`; `from` inclusive, `to` exclusive; newest first, ties by `transactionId` descending |
| `GET /api/v1/accounts/{accountId}/balance` | `200 {"accountId","balanceMinor","transactionCount"}`; unknown account → `0` and `0` |

**Table** (Flyway, `classpath:db/migration/{vendor}`): `transactions(transaction_id` primary key,
`account_id, booked_at` (UTC, milliseconds kept), `amount_minor` (64-bit), `currency` (3),
`description` (140, Unicode)`)`. The `EXPLAIN` checks insert rows into these columns directly.

**Oracle only**: procedure `monthly_totals(p_account_id in varchar2, p_month in date,
p_credits_minor out number, p_debits_minor out number)`: sums of positive amounts and of the
absolute values of negative amounts booked in the calendar month of `p_month`.

**Tuning checks**: after loading 200,000 (PostgreSQL) / 100,000 (MySQL) rows, `EXPLAIN` of
`select transaction_id, booked_at, amount_minor, description from transactions where account_id = ? and booked_at >= ? and booked_at < ? order by booked_at desc, transaction_id desc`
must not be a full table scan (`Seq Scan` / `type = ALL`) and must use a secondary index.

## Steps

1. Dependencies: `spring-boot-starter-jdbc`, `spring-boot-starter-flyway`, `org.flywaydb:flyway-database-postgresql`,
   `org.flywaydb:flyway-mysql`, `org.flywaydb:flyway-sqlserver`, `org.flywaydb:flyway-database-oracle`,
   and the four drivers as `runtimeOnly`: `org.postgresql:postgresql`, `com.mysql:mysql-connector-j`,
   `com.microsoft.sqlserver:mssql-jdbc`, `com.oracle.database.jdbc:ojdbc11` (all versions from Spring Boot).
2. `application.yml`: `spring.flyway.locations: classpath:db/migration/{vendor}`.
3. `V1__transactions.sql` four times, with the right types (COURSE.md 3). Only the primary key: no
   other index yet. Oracle's V1 also creates `monthly_totals` (end the block with `/`).
4. Repository with `JdbcClient` (or Spring Data JDBC), dialect switch for pagination, UTC
   `LocalDateTime`, `DuplicateKeyException` → 409. Controller per the contract.
5. Run `-Pdb=postgres`, then `mysql`, `oracle` (and `sqlserver` only if you opted in). Expect all green **except the two
   `EXPLAIN` checks**: that is the "before" state. Record it.
6. Load the 1M file into the compose PostgreSQL (and at least one more database), time the
   statement query for a busy account (`ACC-000001`, 7,071 rows) and a quiet one (`ACC-000042`,
   531 rows) for one month, save the plans (`assets/README.md` has the load commands).
7. `V2__statement_index.sql` per database. Re-run the plans and timings: "after". The `EXPLAIN`
   checks pass.
8. Liquibase: on a branch (or in a copy of the lab), replace Flyway with one Liquibase changelog
   (YAML) for all four databases; note what was easier and harder.

## Done when

- [ ] `./gradlew :L09-databases:test` passes for all four databases: 23 checks, 0 failures
      (or SQL Server written down as "licence not accepted" if you decide not to accept it).
- [ ] `README.md` holds the before/after table (below) and explains in your words: the four type
      differences that broke a test, why the index columns are in that order, Flyway vs Liquibase
      after doing both.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Load time for 1M rows, per database | `\copy`, `LOAD DATA LOCAL INFILE`, `BULK INSERT`, SQL*Loader or external table (assets/README.md) |
| Statement query before/after the index, busy and quiet account | PostgreSQL `EXPLAIN (ANALYZE, BUFFERS)`: time and shared buffers; MySQL `EXPLAIN ANALYZE`; Oracle `DBMS_XPLAN.DISPLAY_CURSOR(format => 'ALLSTATS LAST')`; SQL Server `SET STATISTICS IO, TIME ON` |
| Index size | `pg_relation_size('ix_...')`, `information_schema.statistics`/`innodb_index_stats`, `USER_SEGMENTS`, `sp_spaceused` |
| Insert cost with the index | time to load the 1M file with and without the index |
| Page 1 vs page 500 (size 20) | OFFSET cost; then keyset pagination (stretch) |

## Stretch goals

- Keyset pagination (`?afterBookedAt=&afterId=`) and the same measurements at page 500.
- A covering index (`include (amount_minor, description)` on PostgreSQL/SQL Server) and an
  index-only scan; compare with the plain index.
- Call `monthly_totals` from the API with `SimpleJdbcCall` when the vendor is Oracle (Spring profile `oracle`).
- Partition `transactions` by month (PostgreSQL declarative partitioning or Oracle interval partitioning) and look at partition pruning in the plan.
- Load the Berka Czech bank dataset (`ledgerflow/data/download/README.md`) and tune a join.

## How to verify

The checks start red. Expected first failures with `-Pdb=postgres`:
`PostgresCheck > a_transaction_is_stored_and_read_back_unchanged() FAILED ... POST /api/v1/transactions -> {"status":404,...}`
and `PostgresCheck > the_statement_query_uses_an_index_after_tuning() FAILED ... PSQLException: ERROR: relation "transactions" does not exist`.
`-Pdb=sqlserver` fails on `ContainerLaunchException` until you accept the licence.
