# L08 — Spring Batch and ISO 20022 statements: exercise

## Goal

Build `reconciliationJob`: a Spring Batch job that reads 60 camt.053.001.14 bank statements,
reconciles every entry against the internal ledger extract and writes the 39 breaks the assets
were built with. Then crash it in the middle and restart it, and feed it a truncated file.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Ports: PostgreSQL on host port **5436** (`docker compose up -d` here). The checks start their own
  PostgreSQL with Testcontainers on a random port. Nothing else.
- RAM: about 256 MB for the compose PostgreSQL, about 1 GB more while the checks run (JVM + container).
- Read `COURSE.md` and `assets/README.md`. Docker Desktop must be running. Python 3 only if you want
  to regenerate the assets.
- Run the checks: `./gradlew :L08-batch-iso20022:test`. 5 checks fail.
- **The official XSD (optional, only for the JAXB route or for XSD validation).** It is not in this
  repository because the ISO 20022 terms of use do not clearly allow redistributing it. Get it
  yourself: open https://www.iso20022.org/iso-20022-message-definitions, search `camt.053`, open
  "BankToCustomerStatementV14" (`camt.053.001.14`) and download the schema; the file is
  `camt.053.001.14_0.xsd` (as of 2026). Save it as `labs/L08-batch-iso20022/src/main/xsd/camt.053.001.14.xsd`
  and add `src/main/xsd/*.xsd` to `.gitignore`. In LedgerFlow the same file lives in
  `data/raw/xsd/` (git-ignored); copy it from there if you already downloaded it.

## The contract

**Job**: a `Job` bean named `reconciliationJob`, started with `JobOperator.start(job, params)`.

| Identifying job parameter | Type | Meaning |
|---|---|---|
| `runId` | String | The reconciliation run (in real life the business date). Same value = same `JobInstance` |
| `statementsDir` | String | Folder with the `*.xml` statements; read files in **file-name order** |
| `ledgerExtract` | String | CSV `account_id,iban,end_to_end_id,value_date,signed_amount_minor,currency` with a header |

**Steps the checks look at**: a chunk-oriented step named **`matchStatementEntries`** with a
**commit interval of 25**, whose reader returns one item per statement `Ntry` and whose writer
inserts the bank-side breaks (`MISSING_IN_LEDGER`, `AMOUNT_MISMATCH`, `DATE_MISMATCH`). Other steps
are your choice (see the diagram in COURSE.md 3).

**Matching**: key = statement `Acct/Id/IBAN` + `EndToEndId`. Amount = `Amt` in minor units, negative
when `CdtDbtInd` is `DBIT`. Value date = `ValDt/Dt`. Break types as in COURSE.md 3; when both amount
and date differ, the break is `AMOUNT_MISMATCH`.

**Tables the checks read** (create them with Flyway; types are yours, the checks cast to text):

| Table | Columns the checks read |
|---|---|
| `recon_break` | `run_id`, `break_type`, `iban`, `end_to_end_id`, `bank_amount_minor`, `ledger_amount_minor`, `bank_value_date`, `ledger_value_date` (the side that is missing is `null`; dates as `date`, printed `YYYY-MM-DD`) |
| `recon_rejected_file` | `run_id`, `file_name` (no folder), `reason` (not empty) |
| `batch_*` | the standard Spring Batch JDBC schema |

**Behaviour**

| Situation | Expected |
|---|---|
| Normal run | `COMPLETED`; rows in `recon_break` for the run = `assets/expected-breaks.csv` exactly |
| Same parameters after `COMPLETED` | `JobInstanceAlreadyCompleteException`, nothing written |
| A database error while writing a chunk | job `FAILED`; started again with the same parameters it continues after the last committed chunk (reads fewer than half the entries again) and ends with exactly the expected breaks |
| A statement that is not well-formed XML | the file is skipped (none of its entries reconciled), one `recon_rejected_file` row, job still `COMPLETED` |

The restart check makes PostgreSQL refuse the `recon_break` insert of `E2E-0000005148` (last file,
ACC-000038 March) with a trigger, then drops the trigger and restarts. So do not skip or retry
`DataAccessException`s.

## Steps

1. Dependencies: `spring-boot-starter-batch-jdbc` (in Boot 4 `spring-boot-starter-batch` alone gives
   an in-memory job repository that cannot restart), `spring-boot-starter-flyway`,
   `org.flywaydb:flyway-database-postgresql`, `runtimeOnly("org.postgresql:postgresql")`. Parsing:
   either JAXB (`org.springframework:spring-oxm`, `jakarta.xml.bind:jakarta.xml.bind-api`,
   `org.glassfish.jaxb:jaxb-runtime`, classes generated from the XSD) or Prowide
   (`com.prowidesoftware:pw-iso20022:SRU2025-10.4.0`, which has `MxCamt05300114`; checked 2026-12-17), or plain
   StAX/DOM for the five fields you need. Pick one and write why in README.md.
2. `application.yml`: datasource for the compose PostgreSQL, `spring.batch.jdbc.initialize-schema: always`,
   `spring.batch.job.enabled: false`.
3. `V1__reconciliation.sql`: `recon_break`, `recon_rejected_file`, and a staging table for the
   ledger lines of a run (with a `matched` flag).
4. Step `loadLedger` (tasklet or chunk): ledger extract → staging table for this `runId`.
5. Step `validateStatements`: every file must be well-formed (optionally XSD-valid, opening + entries
   = closing); bad ones → `recon_rejected_file`.
6. Step `matchStatementEntries`: a `@StepScope` restartable reader over the good files in name
   order, a processor that looks up the ledger line and decides the break type, a writer that
   inserts breaks and marks the ledger line matched **in the same transaction**.
7. Step `ledgerOnly`: unmatched ledger lines of the run → `MISSING_IN_BANK`.
8. Run the checks until they pass. Then run it by hand against the compose database (a
   `CommandLineRunner` or a tiny `/runs` endpoint that calls `JobOperator`) and look at the
   `batch_step_execution` table.

## Done when

- [ ] `./gradlew :L08-batch-iso20022:test` passes: 5 checks, 0 failures.
- [ ] `README.md` in this folder explains in your words: what a `JobInstance` is and why `runId`
      must not be random, what exactly is saved after each chunk, why the truncated file is
      rejected before the chunk step and not skipped entry by entry, and JAXB vs Prowide for you.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Throughput (entries/s) | `batch_step_execution`: `read_count / (end_time - start_time)` of `matchStatementEntries` |
| Commit interval effect | Same run with chunk 1, 25, 500: duration and `commit_count` |
| Scale | `make_assets.py` builds 20 accounts × 3 months; change `ACCOUNTS`/the month list to 200 accounts (or LedgerFlow's `generate.py --customers 5000 --months 12`) and measure again; note memory (`-Xmx256m`) with your reader |
| Restart saving | Kill the JVM (not the DB) in the middle of a big run; how many entries did the restart read? |

## Stretch goals

- Validate each file against the official XSD (`SchemaFactory.newInstance(W3C_XML_SCHEMA_NS_URI)`) and reject a file whose `CLBD` ≠ `OPBD` + entries.
- Replace your reader with `MultiResourceItemReader` + `StaxEventItemReader` + `Jaxb2Marshaller` and prove the restart check still passes.
- Partition `matchStatementEntries` by account (`Partitioner`, one partition per IBAN) and compare throughput.
- Write the report as a CSV with `FlatFileItemWriter` in a last step, and a camt.053 for the bank side with tolerance matching (same amount and date ± 1 day, no `EndToEndId`).

## How to verify

The checks start red. Expected first failure:
`ReconciliationJobCheck > statements_reconcile_to_exactly_the_expected_breaks() FAILED ... AssertionError: [no JobOperator bean: add spring-boot-starter-batch-jdbc (EXERCISE.md step 1)]`
and in `RestartCheck`: `PSQLException: ERROR: relation "recon_break" does not exist` (no migration yet).
