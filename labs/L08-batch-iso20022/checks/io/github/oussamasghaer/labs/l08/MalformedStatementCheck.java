package io.github.oussamasghaer.labs.l08;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@DisplayName("L08: a malformed statement is skipped and reported, the rest is reconciled")
@SpringBootTest(properties = "spring.batch.job.enabled=false")
class MalformedStatementCheck {

    @Autowired
    ApplicationContext context;

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        BatchLab.register(registry);
    }

    @Test
    void truncated_statement_is_skipped_and_reported(@TempDir Path inbox) throws Exception {
        try (var files = Files.list(BatchLab.STATEMENTS)) {
            for (Path f : files.toList()) {
                Files.copy(f, inbox.resolve(f.getFileName()));
            }
        }
        Files.copy(BatchLab.MALFORMED, inbox.resolve(BatchLab.MALFORMED.getFileName()));
        String runId = BatchLab.newRunId("malformed");

        var execution = BatchLab.run(context, BatchLab.parameters(runId, inbox, BatchLab.LEDGER_EXTRACT));

        assertThat(execution.getStatus()).as("one bad file must not fail the night's run: " + execution.getAllFailureExceptions())
                .isEqualTo(BatchStatus.COMPLETED);
        var rejected = BatchLab.rejectedFiles(runId);
        assertThat(rejected).as("recon_rejected_file rows for run " + runId).hasSize(1);
        assertThat(rejected.getFirst()).startsWith(BatchLab.MALFORMED.getFileName() + ",").doesNotEndWith(",");
        assertThat(BatchLab.breaks(runId)).as("none of the truncated file's entries may be reconciled")
                .containsExactlyInAnyOrderElementsOf(BatchLab.expectedBreaks());
    }
}
