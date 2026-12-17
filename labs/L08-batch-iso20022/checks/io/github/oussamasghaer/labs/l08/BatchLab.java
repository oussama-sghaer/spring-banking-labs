package io.github.oussamasghaer.labs.l08;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** PostgreSQL for all checks, the asset paths, and helpers that start your job and read its output tables. */
final class BatchLab {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine");

    static final Path ASSETS = Path.of("assets").toAbsolutePath();
    static final Path STATEMENTS = ASSETS.resolve("statements");
    static final Path LEDGER_EXTRACT = ASSETS.resolve("ledger-extract.csv");
    static final Path MALFORMED = ASSETS.resolve("malformed/camt053-ACC-000017-202602-resend.xml");
    static final String MATCH_STEP = "matchStatementEntries";
    static final int STATEMENT_ENTRIES = 502;   // Ntry elements in assets/statements (see assets/README.md)

    static {
        POSTGRES.start();
    }

    private BatchLab() {
    }

    static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    static String newRunId(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /** The identifying parameters of one reconciliation run (EXERCISE.md "The contract"). */
    static JobParameters parameters(String runId, Path statementsDir, Path ledgerExtract) {
        return new JobParametersBuilder()
                .addString("runId", runId)
                .addString("statementsDir", statementsDir.toString())
                .addString("ledgerExtract", ledgerExtract.toString())
                .toJobParameters();
    }

    /** Starts (or restarts, when the same parameters failed before) reconciliationJob and waits for the end. */
    static JobExecution run(ApplicationContext context, JobParameters parameters) throws Exception {
        JobOperator operator = context.getBeanProvider(JobOperator.class).getIfAvailable();
        assertThat(operator).as("no JobOperator bean: add spring-boot-starter-batch-jdbc (EXERCISE.md step 1)").isNotNull();
        assertThat(context.containsBean("reconciliationJob")).as("no Job bean named 'reconciliationJob'").isTrue();
        return operator.start(context.getBean("reconciliationJob", Job.class), parameters);
    }

    static StepExecution step(JobExecution execution, String name) {
        return execution.getStepExecutions().stream().filter(s -> s.getStepName().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("job has no step named '" + name + "'; steps: "
                        + execution.getStepExecutions().stream().map(StepExecution::getStepName).toList()));
    }

    /** One line per row of recon_break for the run, in the column order of expected-breaks.csv; null = empty. */
    static List<String> breaks(String runId) throws Exception {
        return query("""
                select break_type::text, iban::text, end_to_end_id::text,
                       coalesce(bank_amount_minor::text, ''), coalesce(ledger_amount_minor::text, ''),
                       coalesce(bank_value_date::text, ''), coalesce(ledger_value_date::text, '')
                from recon_break where run_id::text = ?""", 7, runId);
    }

    static List<String> rejectedFiles(String runId) throws Exception {
        return query("select file_name::text, coalesce(reason::text, '') from recon_rejected_file where run_id::text = ?", 2, runId);
    }

    static List<String> expectedBreaks() throws IOException {
        return Files.readAllLines(ASSETS.resolve("expected-breaks.csv")).stream().skip(1).filter(l -> !l.isBlank()).toList();
    }

    static void sql(String sql) throws Exception {
        try (var c = connection(); var s = c.createStatement()) {
            s.execute(sql);
        }
    }

    static List<String> query(String sql, int columns, Object... params) throws Exception {
        List<String> rows = new ArrayList<>();
        try (var c = connection(); var s = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                s.setObject(i + 1, params[i]);
            }
            try (var r = s.executeQuery()) {
                while (r.next()) {
                    List<String> cells = new ArrayList<>();
                    for (int i = 1; i <= columns; i++) {
                        cells.add(r.getString(i));
                    }
                    rows.add(String.join(",", cells));
                }
            }
        }
        return rows;
    }

    private static java.sql.Connection connection() throws Exception {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
