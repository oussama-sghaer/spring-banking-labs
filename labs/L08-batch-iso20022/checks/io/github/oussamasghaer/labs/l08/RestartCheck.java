package io.github.oussamasghaer.labs.l08;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@DisplayName("L08: a failed run restarts from the chunk that failed")
@SpringBootTest(properties = "spring.batch.job.enabled=false")
class RestartCheck {

    /** A bank-side break in the last statement file (ACC-000038, March): its chunk is late in the run. */
    static final String POISON_E2E = "E2E-0000005148";

    @Autowired
    ApplicationContext context;

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        BatchLab.register(registry);
    }

    @Test
    void a_failed_run_restarts_from_the_failed_chunk_without_duplicates() throws Exception {
        String runId = BatchLab.newRunId("restart");
        var parameters = BatchLab.parameters(runId, BatchLab.STATEMENTS, BatchLab.LEDGER_EXTRACT);
        // The database refuses one break row of this run only: the chunk that holds it rolls back and the job fails.
        BatchLab.sql("""
                create or replace function l08_fail_once() returns trigger language plpgsql as $$
                begin
                  if new.run_id::text = '%s' and new.end_to_end_id::text = '%s' then
                    raise exception 'L08 check: simulated database failure';
                  end if;
                  return new;
                end $$""".formatted(runId, POISON_E2E));
        BatchLab.sql("create trigger l08_fail_once before insert on recon_break for each row execute function l08_fail_once()");
        try {
            var first = BatchLab.run(context, parameters);
            assertThat(first.getStatus()).as("first run must fail on the simulated database error").isEqualTo(BatchStatus.FAILED);
            assertThat(BatchLab.step(first, BatchLab.MATCH_STEP).getCommitCount()).as("chunks committed before the failure").isPositive();
        } finally {
            BatchLab.sql("drop trigger if exists l08_fail_once on recon_break");
        }

        var second = BatchLab.run(context, parameters);   // same identifying parameters = restart of the failed instance

        assertThat(second.getStatus()).as("restart, failures: " + second.getAllFailureExceptions()).isEqualTo(BatchStatus.COMPLETED);
        long reread = BatchLab.step(second, BatchLab.MATCH_STEP).getReadCount();
        assertThat(reread).as("entries read again on restart: only from the failed chunk on, not all " + BatchLab.STATEMENT_ENTRIES)
                .isPositive().isLessThan(BatchLab.STATEMENT_ENTRIES / 2);
        assertThat(BatchLab.breaks(runId)).as("no break lost or written twice across the two executions")
                .containsExactlyInAnyOrderElementsOf(BatchLab.expectedBreaks());
    }
}
