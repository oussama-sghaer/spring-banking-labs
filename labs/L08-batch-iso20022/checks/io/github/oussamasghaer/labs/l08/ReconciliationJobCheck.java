package io.github.oussamasghaer.labs.l08;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.launch.JobInstanceAlreadyCompleteException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@DisplayName("L08: camt.053 statements reconciled against the ledger extract")
@SpringBootTest(properties = "spring.batch.job.enabled=false")
class ReconciliationJobCheck {

    @Autowired
    ApplicationContext context;

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        BatchLab.register(registry);
    }

    @Test
    void statements_reconcile_to_exactly_the_expected_breaks() throws Exception {
        String runId = BatchLab.newRunId("full");
        var execution = BatchLab.run(context, BatchLab.parameters(runId, BatchLab.STATEMENTS, BatchLab.LEDGER_EXTRACT));

        assertThat(execution.getStatus()).as("job status, failures: " + execution.getAllFailureExceptions()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(BatchLab.breaks(runId)).as("rows of recon_break for run " + runId + " vs assets/expected-breaks.csv")
                .containsExactlyInAnyOrderElementsOf(BatchLab.expectedBreaks());
    }

    @Test
    void every_statement_entry_is_read_once_in_chunks_of_25() throws Exception {
        String runId = BatchLab.newRunId("count");
        var execution = BatchLab.run(context, BatchLab.parameters(runId, BatchLab.STATEMENTS, BatchLab.LEDGER_EXTRACT));

        var step = BatchLab.step(execution, BatchLab.MATCH_STEP);
        assertThat(step.getReadCount()).as("entries read by " + BatchLab.MATCH_STEP).isEqualTo(BatchLab.STATEMENT_ENTRIES);
        assertThat(step.getCommitCount()).as("commits of " + BatchLab.MATCH_STEP + " (502 entries, chunk size 25)").isBetween(21L, 22L);
    }

    @Test
    void a_run_is_kept_in_the_jdbc_job_repository_and_cannot_run_twice() throws Exception {
        String runId = BatchLab.newRunId("once");
        var parameters = BatchLab.parameters(runId, BatchLab.STATEMENTS, BatchLab.LEDGER_EXTRACT);
        assertThat(BatchLab.run(context, parameters).getStatus()).isEqualTo(BatchStatus.COMPLETED);

        assertThat(BatchLab.query("select parameter_value from batch_job_execution_params where parameter_name = 'runId' and parameter_value = ?", 1, runId))
                .as("runId stored as a job parameter in PostgreSQL (batch_job_execution_params)").hasSize(1);
        assertThatThrownBy(() -> BatchLab.run(context, parameters))
                .as("the same run started again must be refused, not reconciled twice")
                .isInstanceOf(JobInstanceAlreadyCompleteException.class);
        assertThat(BatchLab.breaks(runId)).hasSize(BatchLab.expectedBreaks().size());
    }
}
