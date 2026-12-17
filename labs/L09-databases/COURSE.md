# L09 — Databases: Oracle and PL/SQL, SQL Server, MySQL, Flyway vs Liquibase, SQL tuning: course

> Read this before EXERCISE.md. Time: about 4 hours of reading and trying the examples.
> Tools: Oracle Database 23ai Free, SQL Server 2025 Developer, MySQL 9.7, PostgreSQL 18, Spring Boot 4.2 (JDBC, Flyway), Testcontainers 2.

## 1. Why it exists

Banks rarely run on one database. The core banking system is often Oracle (with business logic in
PL/SQL packages written 20 years ago), the card or CRM platform is SQL Server, a newer digital
channel runs on PostgreSQL, and a vendor product brings MySQL. A Java developer in a bank is
expected to write a repository that works on the database the bank already has, read a PL/SQL
procedure and call it, ship schema changes with a migration tool, and explain why a statement page
takes 4 seconds and how one index makes it 4 milliseconds.

The portable part is smaller than it looks. SQL is a standard, but every database differs in
types (`NUMBER` vs `BIGINT`, `VARCHAR2` vs `NVARCHAR`), time (`TIMESTAMP` vs `DATETIME2` vs
`DATETIME(3)`), pagination, identity columns, text encoding, and what the optimiser does with your
query. This lab makes you meet each difference once, with tests that run on all four.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Dialect | The database-specific flavour of SQL (types, functions, pagination, DDL) |
| PL/SQL | Oracle's procedural language: procedures, functions, packages, triggers inside the database |
| T-SQL | SQL Server's procedural dialect; MySQL and PostgreSQL have their own (`plpgsql`) |
| Stored procedure | Named code in the database, called with `{call name(?, ?)}` from JDBC; `OUT` parameters return values |
| Migration | A versioned, ordered change to the schema (`V1__init.sql`, `V2__index.sql`) applied once and recorded |
| Flyway | Migration tool: plain SQL files, history table `flyway_schema_history`, checksums |
| Liquibase | Migration tool: changelogs (YAML/XML/SQL) of changesets, database-independent change types, rollback blocks |
| `{vendor}` | Spring Boot placeholder in `spring.flyway.locations`, replaced by `postgresql`, `mysql`, `sqlserver`, `oracle` |
| Execution plan | How the optimiser will run a query: scans, index use, joins, sorts, estimated rows and cost |
| `EXPLAIN` / `EXPLAIN ANALYZE` | Show the plan (PostgreSQL, MySQL); `ANALYZE` actually runs it and shows real times |
| `EXPLAIN PLAN FOR` + `DBMS_XPLAN` | Oracle's way; `SET SHOWPLAN_XML ON` / actual plan in SQL Server |
| Full table scan / Seq Scan / `type: ALL` | Every row is read: fine for 100 rows, deadly for 100 million |
| Composite index | An index on several columns; column order matters (equality first, then range, then sort) |
| Covering index | Holds every column the query needs, so the table is not touched (`INCLUDE` in SQL Server/PostgreSQL) |
| Statistics | Row counts and value distributions the optimiser uses (`ANALYZE`, `DBMS_STATS`, `UPDATE STATISTICS`) |
| Selectivity | Fraction of rows a predicate keeps: low selectivity = good index candidate |

## 3. How it works

```mermaid
flowchart LR
    A[HTTP: TransactionController] --> B[TransactionRepository<br/>JdbcClient, one SQL per operation]
    B --> D{Dialect}
    D -->|postgresql / oracle / sqlserver| P1[ORDER BY ... OFFSET ? ROWS FETCH NEXT ? ROWS ONLY]
    D -->|mysql| P2[ORDER BY ... LIMIT ? OFFSET ?]
    F[Flyway at start-up] -->|classpath:db/migration/{vendor}| S[(transactions table<br/>+ index, + PL/SQL on Oracle)]
    B --> S
```

The four type maps you need for the `transactions` table:

| Column | PostgreSQL | MySQL | SQL Server | Oracle |
|---|---|---|---|---|
| ids, text | `varchar(n)` (UTF-8) | `varchar(n)` with `utf8mb4` | **`nvarchar(n)`** (`varchar` is not Unicode before UTF-8 collations) | `varchar2(n char)` |
| amount in cents | `bigint` | `bigint` | `bigint` | `number(19)` |
| UTC timestamp with ms | `timestamp(3)` | **`datetime(3)`** (plain `datetime` drops ms) | **`datetime2(3)`** (`datetime` rounds to 1/300 s) | `timestamp(3)` |
| 3-letter code | `char(3)` | `char(3)` | `nchar(3)` | `char(3 char)` |

How the optimiser reads the statement query
`where account_id = ? and booked_at >= ? and booked_at < ? order by booked_at desc, transaction_id desc`:
with only the primary key on `transaction_id`, every row is read and sorted. With an index on
`(account_id, booked_at, transaction_id)` it jumps to the account, walks one month of entries
already in order (backwards for `desc`), and stops after the page.

## 4. Annotated examples

### 4.1 One repository, four databases

```java
String page = isMySql ? "limit ? offset ?" : "offset ? rows fetch next ? rows only";   // both need ORDER BY
List<Transaction> items = jdbc.sql("""
        select transaction_id, account_id, booked_at, amount_minor, currency, description
        from transactions where account_id = ? and booked_at >= ? and booked_at < ?
        order by booked_at desc, transaction_id desc """ + page)
    .params(accountId, utc(from), utc(to), first, second)
    .query(this::map).list();
```

Decide the dialect once from `DataSource.getConnection().getMetaData().getDatabaseProductName()`, or
use Spring Data JDBC / jOOQ / Hibernate, which do it for you. Store `LocalDateTime` in UTC
(`LocalDateTime.ofInstant(instant, ZoneOffset.UTC)`) so the JVM time zone never shifts a booking.

### 4.2 Duplicate key → 409 on every database

Each driver throws a different vendor code (PostgreSQL `23505`, MySQL `1062`, SQL Server `2627`,
Oracle `ORA-00001`). Spring's `SQLErrorCodeSQLExceptionTranslator` maps all of them to
`DuplicateKeyException`: catch that, not `SQLException`.

### 4.3 Flyway per vendor

```yaml
spring.flyway.locations: classpath:db/migration/{vendor}
```

```
db/migration/postgresql/V1__transactions.sql   db/migration/oracle/V1__transactions.sql (+ procedure)
db/migration/mysql/V1__transactions.sql        db/migration/sqlserver/V1__transactions.sql
```

Add one Flyway module per database: `flyway-database-postgresql`, `flyway-mysql`, `flyway-sqlserver`,
`flyway-database-oracle` (Flyway 10+ split them out of the core).

### 4.4 A PL/SQL procedure in a Flyway migration

```sql
create or replace procedure monthly_totals(
    p_account_id in varchar2, p_month in date,
    p_credits_minor out number, p_debits_minor out number) as
begin
  select nvl(sum(case when amount_minor > 0 then amount_minor end), 0),
         nvl(sum(case when amount_minor < 0 then -amount_minor end), 0)
    into p_credits_minor, p_debits_minor
    from transactions
   where account_id = p_account_id
     and booked_at >= cast(trunc(p_month, 'MM') as timestamp)
     and booked_at <  cast(add_months(trunc(p_month, 'MM'), 1) as timestamp);
end;
/
```

The `/` on its own line ends the PL/SQL block for Flyway (and SQL*Plus); `;` alone would cut the
block in the middle. From Java: `SimpleJdbcCall` or a plain `CallableStatement` with
`registerOutParameter(3, Types.NUMERIC)`.

### 4.5 Liquibase, the same table

```yaml
databaseChangeLog:
  - changeSet:
      id: 1
      author: oussama
      changes:
        - createTable:
            tableName: transactions
            columns:
              - column: { name: transaction_id, type: varchar(64), constraints: { primaryKey: true } }
              - column: { name: booked_at, type: timestamp(3), constraints: { nullable: false } }
      rollback:
        - dropTable: { tableName: transactions }
```

Liquibase translates `varchar`/`timestamp` per database, keeps `DATABASECHANGELOG` +
`DATABASECHANGELOGLOCK`, and supports `rollback` and contexts/labels. Flyway is plain SQL (what you
write is what runs) and is simpler to review. Banks use both; many prefer Flyway for SQL review by
DBAs and Liquibase where one changelog must target several databases.

### 4.6 Reading a plan

```sql
-- PostgreSQL
explain (analyze, buffers) select ... ;      -- Seq Scan on transactions (actual rows=531 loops=1) Rows Removed by Filter: 999469
-- MySQL
explain format=traditional select ... ;      -- type=ALL key=NULL rows=998,000   → type=range key=ix_tx_account_booked rows=48
-- Oracle
explain plan for select ... ; select * from table(dbms_xplan.display);   -- TABLE ACCESS FULL → INDEX RANGE SCAN DESCENDING
-- SQL Server (SSMS: Ctrl+M, or)
set statistics io on; select ... ;           -- logical reads 9,000 → 6
```

Then fix and measure again: `create index ix_tx_account_booked on transactions (account_id, booked_at, transaction_id);`
and refresh statistics (`analyze`, `analyze table`, `dbms_stats.gather_table_stats`, `update statistics`).

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| `varchar` on SQL Server for customer text | "Café" becomes "Caf?" | `nvarchar` (or a UTF-8 collation) |
| `datetime` on MySQL or SQL Server | Milliseconds lost or rounded: two bookings swap order | `datetime(3)` / `datetime2(3)` |
| `int` for cents | Overflows at 21,474,836.47 EUR | `bigint` / `number(19)` |
| Pagination without a unique `ORDER BY` tail | Rows repeat or vanish between pages | Add the primary key as the last sort column |
| `OFFSET` deep into a big table | Page 5,000 reads 100,000 rows | Keyset pagination (`where (booked_at, id) < (?, ?)`) |
| Index on `(booked_at, account_id)` | The range column first: the account filter cannot narrow it | Equality columns first, then range, then sort |
| Function on the indexed column (`trunc(booked_at)`, `date(booked_at)`) | Index ignored | Compare the column to a range |
| Tuning without fresh statistics | Plan does not change after the new index | `ANALYZE` / `DBMS_STATS` / `UPDATE STATISTICS` |
| Editing an applied Flyway migration | Checksum mismatch, the app refuses to start | Never edit: add `V3__fix.sql` |
| Running all four databases at once | 5 GB of RAM, the laptop swaps | `-Pdb=...` and compose profiles, one at a time |

## 6. Interview questions

1. **How do you make one repository work on Oracle and PostgreSQL?** Standard SQL where possible, a dialect switch for pagination and types, per-vendor migrations, and the same tests run on both with Testcontainers.
2. **`VARCHAR2(20)` vs `VARCHAR2(20 CHAR)` in Oracle?** Bytes vs characters; with UTF-8 an accented name can exceed 20 bytes.
3. **How do you call a PL/SQL procedure with OUT parameters from Spring?** `SimpleJdbcCall` or `CallableStatement` with `registerOutParameter`; for packages `package.procedure`.
4. **Flyway or Liquibase?** Flyway: plain versioned SQL, simple, DBA-readable. Liquibase: database-independent changesets, rollback, contexts. Both: never edit an applied migration.
5. **How do you find why a query is slow?** Get the actual plan (`EXPLAIN ANALYZE`, `DBMS_XPLAN.DISPLAY_CURSOR`, actual execution plan), look for full scans, bad row estimates and sorts, check statistics, then index or rewrite and measure again.
6. **What makes a good composite index for `where a = ? and b between ? and ? order by b`?** `(a, b)`: equality first, then the range/sort column; add columns to cover the select list if it is hot.
7. **Why can an index make a query slower?** Low selectivity (the optimiser reads most of the table through random I/O) and every insert/update must maintain it.
8. **OFFSET pagination vs keyset?** OFFSET reads and discards skipped rows; keyset continues from the last key and stays fast at any depth, but cannot jump to page N.
9. **`datetime` vs `datetime2` in SQL Server?** `datetime` has 3.33 ms precision and a 1753 minimum; `datetime2` has up to 100 ns precision and a wider range.
10. **How do you test database-specific code in CI?** Testcontainers with the exact production image tag, one container per database, tagged tests so heavy databases run in a separate job.

## 7. Further reading (in this order)

1. Oracle Database 23ai Free: https://www.oracle.com/database/free/ and the PL/SQL Language Reference: https://docs.oracle.com/en/database/oracle/oracle-database/23/lnpls/
2. Oracle SQL Tuning Guide, "Reading Execution Plans": https://docs.oracle.com/en/database/oracle/oracle-database/23/tgsql/
3. SQL Server on Linux containers: https://learn.microsoft.com/sql/linux/sql-server-linux-docker-container-deployment and data types: https://learn.microsoft.com/sql/t-sql/data-types/data-types-transact-sql
4. MySQL 9.7 `EXPLAIN` output: https://dev.mysql.com/doc/refman/9.7/en/explain-output.html
5. PostgreSQL "Using EXPLAIN": https://www.postgresql.org/docs/18/using-explain.html
6. Use The Index, Luke (free book on SQL indexing for developers): https://use-the-index-luke.com/
7. Flyway documentation: https://documentation.red-gate.com/flyway and Liquibase: https://docs.liquibase.com/
8. Spring Boot "Database Initialization" (Flyway/Liquibase, `{vendor}`): https://docs.spring.io/spring-boot/how-to/data-initialization.html
9. Testcontainers database modules: https://java.testcontainers.org/modules/databases/
