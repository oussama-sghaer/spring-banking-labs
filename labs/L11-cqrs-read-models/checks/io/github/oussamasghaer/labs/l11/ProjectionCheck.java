package io.github.oussamasghaer.labs.l11;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Rebuild from the event stream gives exactly the expected read models, every time, and replays change nothing. */
@SpringBootTest(classes = ReadModelApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
class ProjectionCheck {

    static final int UNIQUE_EVENTS = 384;          // assets/fixture-stats.txt: 393 delivered, 9 duplicates
    static final int STATEMENT_LINES = 362;
    static final int REVERSED_LINES = 12;

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        ReadModelLab.register(registry);
    }

    @Test
    void rebuild_projects_every_account_exactly() throws Exception {
        assertThat(ReadModelLab.rebuild(port)).as("eventsApplied (duplicates are not applied twice)").isEqualTo(UNIQUE_EVENTS);

        assertThat(ReadModelLab.accountViews()).containsExactlyEntriesOf(ReadModelLab.expectedAccountViews());
    }

    @Test
    void statement_lines_keep_reversed_payments_flagged() throws Exception {
        ReadModelLab.rebuild(port);

        Map<String, String> lines = ReadModelLab.statementLines();
        assertThat(lines).hasSize(STATEMENT_LINES);
        assertThat(lines.values().stream().filter(v -> v.endsWith(",true"))).hasSize(REVERSED_LINES);
        assertThat(lines).containsEntry("PAY-0000701:ACC-000051", "ACC-000051,-2351,false");
        assertThat(ReadModelLab.indexedDocuments()).as("one search document per statement line").isEqualTo(STATEMENT_LINES);
    }

    @Test
    void rebuild_twice_gives_the_same_read_models() throws Exception {
        ReadModelLab.rebuild(port);
        var accounts = ReadModelLab.accountViews();
        var lines = ReadModelLab.statementLines();

        ReadModelLab.rebuild(port);

        assertThat(ReadModelLab.accountViews()).isEqualTo(accounts);
        assertThat(ReadModelLab.statementLines()).isEqualTo(lines);
        assertThat(ReadModelLab.indexedDocuments()).isEqualTo(STATEMENT_LINES);
    }

    @Test
    void replaying_already_applied_events_changes_nothing() throws Exception {
        ReadModelLab.rebuild(port);
        var accounts = ReadModelLab.accountViews();
        var lines = ReadModelLab.statementLines();

        assertThat(ReadModelLab.apply(port, "replay-batch.jsonl")).as("eventsApplied for 50 redelivered events").isZero();
        assertThat(ReadModelLab.apply(port, "events.jsonl")).as("eventsApplied for the whole stream again").isZero();

        assertThat(ReadModelLab.accountViews()).isEqualTo(accounts);
        assertThat(ReadModelLab.statementLines()).isEqualTo(lines);
        assertThat(ReadModelLab.indexedDocuments()).isEqualTo(STATEMENT_LINES);
    }
}
