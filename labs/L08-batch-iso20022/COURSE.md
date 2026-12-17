# L08 — Spring Batch and ISO 20022 statements: course

> Read this before EXERCISE.md. Time: about 3 hours of reading and trying the examples.
> Tools: Spring Boot 4.2 (Spring Batch 6.1), PostgreSQL 18, ISO 20022 camt.053.001.14, Python 3 (stdlib).

## 1. Why it exists

Every night a bank receives statements from the outside world (correspondent banks, card schemes,
clearing houses) and must prove that its own books say the same thing. That job is
**reconciliation**: line up the bank statement with the internal ledger, entry by entry, and list
every difference (a **break**) for an operations team to investigate before the regulator or the
auditor finds it. A fee the correspondent bank charged but nobody booked, a payment booked twice,
an amount keyed wrong, a value date one day off: each one is a break.

The statements arrive as **ISO 20022 camt.053** XML files ("Bank to Customer Statement"). ISO 20022
is the XML (and now JSON) message standard behind SEPA, TARGET2, CBPR+ (SWIFT's move from MT940 to
camt.053) and most instant-payment schemes. A banking Java developer meets it in nearly every
back-office project.

Reconciliation is a **batch** problem: a large, finite input, processed once, that must survive a
crash at 3 a.m. and continue where it stopped, not from zero and not twice. That is what
**Spring Batch** gives you: chunked processing with a transaction per chunk, a job repository in a
database that remembers how far each run got, restart, skip and retry policies.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| ISO 20022 | The financial message standard: a data dictionary plus message definitions, published as XSD schemas |
| camt.053 | Bank-to-customer statement (end of day). camt.052 = intraday report, camt.054 = debit/credit notification |
| `.001.14` | Message `camt.053`, variant `001`, version `14`. Banks often still exchange older versions (`.001.08`) |
| `Stmt` / `Bal` / `Ntry` | One statement, its balances (`OPBD` opening booked, `CLBD` closing booked), its entries |
| `CdtDbtInd` | `CRDT` (money in) or `DBIT` (money out); amounts in the XML are always positive |
| `EndToEndId` | Reference set by the payer that travels unchanged through every bank: the natural match key |
| `BookgDt` / `ValDt` | Booking date (when the bank booked it) / value date (from when interest counts) |
| Break | A difference between the statement and the ledger that someone must explain |
| Job / JobInstance / JobExecution | The definition / one logical run (job + identifying parameters) / one attempt of that run |
| Step / StepExecution | A phase of a job / one attempt of that phase, with read, write, commit, skip counts |
| Chunk (commit interval) | Read N items, process them, write them, commit: one transaction per chunk |
| `ItemReader` / `ItemProcessor` / `ItemWriter` | The three parts of a chunk-oriented step |
| `ItemStream` | A reader or writer that saves its position in the `ExecutionContext` after each chunk: this is what makes restart possible |
| JobRepository | The `BATCH_*` tables that store instances, executions, parameters and contexts |
| Tasklet | A step that does one thing (load a file, call a procedure) instead of read/process/write |
| Skip / retry policy | Which exceptions may skip an item, which may be retried, how many times |
| JAXB | Jakarta XML Binding: generate Java classes from an XSD and unmarshal XML into them |
| Prowide ISO 20022 | Open-source (Apache-2.0) Java model of every ISO 20022 message, with parser and builder |

## 3. How it works

```mermaid
flowchart LR
    subgraph job[reconciliationJob, parameters runId, statementsDir, ledgerExtract]
        A[loadLedger<br/>tasklet: CSV to staging table] --> B[validateStatements<br/>tasklet: bad files to recon_rejected_file]
        B --> C[matchStatementEntries<br/>chunk 25: read Ntry, match, write breaks]
        C --> D[ledgerOnly<br/>tasklet: unmatched ledger lines = MISSING_IN_BANK]
    end
    S[(camt.053 files)] --> B
    S --> C
    L[(ledger-extract.csv)] --> A
    C --> R[(recon_break)]
    D --> R
    job -. state after each chunk .-> J[(BATCH_* tables)]
```

Matching rule (one key, four outcomes): key = account IBAN + `EndToEndId`.

| Statement entry | Ledger line | Amount | Value date | Result |
|---|---|---|---|---|
| yes | yes | equal | equal | matched, no break |
| yes | yes | different | any | `AMOUNT_MISMATCH` |
| yes | yes | equal | different | `DATE_MISMATCH` |
| yes | no | | | `MISSING_IN_LEDGER` |
| no | yes | | | `MISSING_IN_BANK` |

What a restart does: chunk 1 to 13 committed, chunk 14 throws. The step execution is `FAILED`, the
`ExecutionContext` saved after chunk 13 says "reader position = 325". You fix the cause and start
the job **with the same identifying parameters**: Spring Batch sees a failed `JobInstance`, creates
a second `JobExecution`, skips the steps that already `COMPLETED`, reopens the reader at 325 and
continues. Chunk 14's half-written rows were rolled back with its transaction, so nothing is
written twice.

## 4. Annotated examples

### 4.1 A camt.053 entry

```xml
<Ntry>
  <Amt Ccy="EUR">116.11</Amt>          <!-- always positive -->
  <CdtDbtInd>DBIT</CdtDbtInd>           <!-- the sign lives here: -11611 minor units -->
  <Sts><Cd>BOOK</Cd></Sts>              <!-- PDNG entries are not final: do not reconcile them -->
  <BookgDt><Dt>2026-03-25</Dt></BookgDt>
  <ValDt><Dt>2026-03-25</Dt></ValDt>
  <NtryDtls><TxDtls><Refs><EndToEndId>E2E-0000005148</EndToEndId></Refs></TxDtls></NtryDtls>
</Ntry>
```

Convert with `new BigDecimal("116.11").movePointRight(2).longValueExact()`: never `double`.

### 4.2 Two ways to read it

**JAXB from the XSD.** Put the official XSD in `src/main/xsd/`, generate classes at build time
(e.g. the `org.unbroken-dome.xjc` Gradle plugin or `jakarta.xml.bind:jakarta.xml.bind-api` + the
`xjc` tool of `org.glassfish.jaxb:jaxb-xjc`), then stream with StAX and unmarshal one `ReportEntry`
at a time, so a 200 MB file never sits in memory:

```java
XMLStreamReader xml = XMLInputFactory.newFactory().createXMLStreamReader(in);
Unmarshaller u = JAXBContext.newInstance(ReportEntry14.class).createUnmarshaller();
while (xml.hasNext()) {
    if (xml.next() == START_ELEMENT && xml.getLocalName().equals("Ntry")) {
        ReportEntry14 entry = u.unmarshal(xml, ReportEntry14.class).getValue();
    }
}
```

Spring Batch packages that loop as `StaxEventItemReader` (needs `spring-oxm` and a `Jaxb2Marshaller`)
with `fragmentRootElementName("Ntry")`, and `MultiResourceItemReader` chains files in file-name
order. Both are `ItemStream`s: they restart at the right file and entry.

**Prowide ISO 20022** (`com.prowidesoftware:pw-iso20022`, Apache-2.0, checked on Maven Central
2026-12-17: `SRU2025-10.4.0`, about 57 MB because it holds every message): no XSD and no code
generation, `MxCamt05300114.parse(xml)` gives you the whole statement as objects. Easy, but it
loads the whole file, and you must check that the release you pick has the message version you
receive (versions follow SWIFT's yearly "SRU" release). Good for a few thousand entries per file.

### 4.3 A restartable reader you write yourself

```java
class StatementEntryReader implements ItemStreamReader<StatementEntry> {
    private List<StatementEntry> entries; private int next;
    public void open(ExecutionContext ctx) {                 // called once per step execution
        entries = parseAllGoodFilesInNameOrder();            // must be deterministic!
        next = ctx.getInt("entry.index", 0);                 // 0 on a first run, 325 on a restart
    }
    public void update(ExecutionContext ctx) { ctx.putInt("entry.index", next); } // saved in the chunk's transaction
    public StatementEntry read() { return next < entries.size() ? entries.get(next++) : null; } // null = end
}
```

Declare it `@StepScope` so it can take `#{jobParameters['statementsDir']}` and so every execution
gets a fresh instance.

### 4.4 The step (Spring Batch 6 builder)

```java
@Bean Step matchStatementEntries(JobRepository repo, PlatformTransactionManager tm, ...) {
    return new StepBuilder("matchStatementEntries", repo)
            .<StatementEntry, MatchResult>chunk(25).transactionManager(tm)   // 6.x: chunk(int) then transactionManager
            .reader(reader).processor(matcher).writer(breakWriter)
            .build();
}
```

Spring Batch 6 moved packages: `org.springframework.batch.core.job.Job`,
`...core.job.parameters.JobParameters`, `...core.step.Step`, and the item API to
`org.springframework.batch.infrastructure.item.*`. Old blog posts import from the 5.x packages.

### 4.5 Starting and restarting

```java
JobParameters p = new JobParametersBuilder()
        .addString("runId", "2026-03-31")              // identifying: same value = same JobInstance
        .addString("statementsDir", "/inbox/2026-03-31")
        .addString("ledgerExtract", "/extracts/2026-03-31.csv")
        .toJobParameters();
jobOperator.start(job, p);   // FAILED last time? this is the restart. COMPLETED? JobInstanceAlreadyCompleteException
```

### 4.6 Validate the file before you trust a single entry

A truncated file parses fine for its first 300 entries, then throws. If your chunk step read it
directly, those 300 entries are already reconciled when it fails. Check every file first (well-formed,
optionally valid against the XSD with `javax.xml.validation.SchemaFactory`, opening + entries =
closing), record the bad ones, and give the chunk step only the good ones.

### 4.7 The test statements come from a Python script

`assets/make_assets.py` (standard library only) reads the LedgerFlow sample dataset, writes 60
camt.053 files with `xml.etree.ElementTree` and plants 39 breaks with `random.Random(42)`. Read it:
it is 150 lines and shows exactly what the job must find.

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| Boot's default (resourceless) job repository | No restart, no "already completed" protection, nothing to audit | `spring-boot-starter-batch-jdbc` + `spring.batch.jdbc.initialize-schema=always` (or a Flyway migration of the schema) |
| A random or time-based `runId` | Every start is a new instance: a crash means reprocessing from zero, a retry reconciles twice | `runId` = the business date or file batch id |
| Reader that is not an `ItemStream` (plain `ItemReader` over a list) | Restart starts at entry 0 and writes every break again | Save the position in `update()`, or use `StaxEventItemReader`/`MultiResourceItemReader` |
| Non-deterministic file order | The saved position points to a different entry after restart | Sort by file name |
| `skip(Exception.class)` | A database outage is "skipped": breaks silently disappear | Skip only parse/validation exceptions; let infrastructure errors fail the job |
| Amounts as `double` | 0.1 + 0.2 ≠ 0.3 creates false breaks | `BigDecimal` → `long` minor units |
| Ignoring `CdtDbtInd` | Every debit looks like a credit | Sign = `DBIT` → negative |
| `spring.batch.job.enabled` left on with required parameters | The app runs the job at start-up without parameters and fails | Set it to `false` when jobs are started by a scheduler or an API |
| Committing the ISO XSDs to a public repo | ISO's terms of use may not allow redistribution | Keep them in a git-ignored folder; document how to download them |

## 6. Interview questions

1. **What is a reconciliation break? Name four kinds.** A difference between two records of the same money: missing in the ledger, missing in the bank statement, amount mismatch, date mismatch (also duplicates, currency mismatch).
2. **camt.053 vs camt.052 vs camt.054 vs MT940?** End-of-day statement, intraday report, single debit/credit notification; MT940 is the old SWIFT FIN statement that CBPR+ replaces with camt.053.
3. **JobInstance vs JobExecution?** An instance is one logical run identified by job name + identifying parameters; each attempt (first run, restarts) is an execution.
4. **How does Spring Batch restart from the failed chunk?** After each committed chunk it saves the `ExecutionContext` (reader position) in the same transaction; on restart with the same identifying parameters it reopens the reader at that position and skips completed steps.
5. **Why is a chunk a transaction?** Either all writes of the chunk and the saved position commit together or none do, so a crash never leaves half a chunk or a position that disagrees with the data.
6. **Skip vs retry?** Retry: transient failure, try the same item again (deadlock, timeout). Skip: the item itself is bad, log it and continue, within a skip limit.
7. **How do you read a 2 GB XML file?** Stream it (StAX), unmarshal one fragment at a time; never DOM or a whole-document object model.
8. **JAXB from XSD or a library like Prowide?** JAXB: exact, streaming, but you maintain generated code per message version. Prowide: every message and version ready, simpler code, bigger jar, whole-message parsing.
9. **How do you choose the matching key?** A reference both sides keep unchanged, here IBAN + EndToEndId; when missing, fall back to amount + date + counterparty with tolerance, and flag those as weak matches.
10. **How do you make a nightly job safe to re-run?** Business-date `runId`, JDBC job repository, idempotent writes (keyed by run), and a status check before a manual relaunch.

## 7. Further reading (in this order)

1. Spring Batch reference, "The Domain Language of Batch" and "Configuring a Step": https://docs.spring.io/spring-batch/reference/
2. Spring Boot reference, Batch section (job repository, `spring.batch.*` properties): https://docs.spring.io/spring-boot/reference/io/batch.html (look for the Spring Batch page under "How-to Guides" too)
3. ISO 20022 message catalogue (camt.053 under "Cash Management"): https://www.iso20022.org/iso-20022-message-definitions
4. SWIFT CBPR+ and the MT to MX migration (overview): https://www.swift.com/standards/iso-20022
5. Prowide ISO 20022 documentation: https://dev.prowidesoftware.com/latest/open-source/iso20022/
6. Jakarta XML Binding (JAXB): https://eclipse-ee4j.github.io/jaxb-ri/
