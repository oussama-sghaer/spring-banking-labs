package io.github.oussamasghaer.labs.l04;

import static io.github.oussamasghaer.labs.l04.SagaLab.awaitCommands;
import static io.github.oussamasghaer.labs.l04.SagaLab.awaitState;
import static io.github.oussamasghaer.labs.l04.SagaLab.reply;
import static io.github.oussamasghaer.labs.l04.SagaLab.type;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@DisplayName("L04: transfer saga with a transactional outbox")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TransferSagaCheck {

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        SagaLab.register(registry);
    }

    private String start(String from, String to, long amount) throws Exception {
        var response = SagaLab.post(port, SagaLab.transfer(from, to, amount), Map.of());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        return JsonPath.read(response.body(), "$.transferId");
    }

    @Test
    void accepted_transfer_publishes_a_debit_command_through_the_outbox() throws Exception {
        String from = SagaLab.newAccount();
        String id = start(from, SagaLab.newAccount(), 5_000);

        var commands = awaitCommands(id, 1);
        assertThat(commands).as("a DEBIT command keyed by the transferId").hasSize(1);
        assertThat(type(commands.get(0))).isEqualTo("DEBIT");
        assertThat((String) JsonPath.read(commands.get(0).value(), "$.accountId")).isEqualTo(from);
        assertThat(SagaLab.count("select count(*) from outbox where aggregate_id::text = ?", id))
                .as("outbox row written for the transfer").isPositive();
        assertThat(SagaLab.count("select count(*) from outbox where aggregate_id::text = ? and published_at is null", id))
                .as("relay marks rows as published after Kafka acknowledged them").isZero();
    }

    @Test
    void debit_and_credit_ok_completes_the_transfer() throws Exception {
        String to = SagaLab.newAccount();
        String id = start(SagaLab.newAccount(), to, 1_200);
        reply(awaitCommands(id, 1).get(0), "OK");

        var commands = awaitCommands(id, 2);
        assertThat(commands).hasSize(2);
        assertThat(type(commands.get(1))).isEqualTo("CREDIT");
        assertThat((String) JsonPath.read(commands.get(1).value(), "$.accountId")).isEqualTo(to);
        reply(commands.get(1), "OK");

        assertThat(awaitState(port, id, "COMPLETED")).isEqualTo("COMPLETED");
    }

    @Test
    void failed_debit_rejects_without_crediting() throws Exception {
        String id = start(SagaLab.newAccount(), SagaLab.newAccount(), 900_000);
        reply(awaitCommands(id, 1).get(0), "FAILED");

        assertThat(awaitState(port, id, "REJECTED")).isEqualTo("REJECTED");
        assertThat(SagaLab.commands(id, l -> false, Duration.ofSeconds(3))).as("no CREDIT after a failed DEBIT").hasSize(1);
    }

    @Test
    void failed_credit_refunds_the_debit_and_ends_compensated() throws Exception {
        String from = SagaLab.newAccount();
        String id = start(from, "ACC-CLOSED", 700);
        reply(awaitCommands(id, 1).get(0), "OK");
        reply(awaitCommands(id, 2).get(1), "FAILED");

        var commands = awaitCommands(id, 3);
        assertThat(commands).as("DEBIT, CREDIT, then the compensating REFUND").hasSize(3);
        assertThat(type(commands.get(2))).isEqualTo("REFUND");
        assertThat((String) JsonPath.read(commands.get(2).value(), "$.accountId")).isEqualTo(from);
        reply(commands.get(2), "OK");

        assertThat(awaitState(port, id, "COMPENSATED")).isEqualTo("COMPENSATED");
    }

    @Test
    void duplicate_reply_does_not_repeat_the_next_step() throws Exception {
        String id = start(SagaLab.newAccount(), SagaLab.newAccount(), 300);
        var debit = awaitCommands(id, 1).get(0);
        reply(debit, "OK");
        reply(debit, "OK");

        awaitCommands(id, 2);
        var commands = SagaLab.commands(id, l -> false, Duration.ofSeconds(4));
        assertThat(commands.stream().filter(c -> "CREDIT".equals(type(c)))).as("one CREDIT despite two DEBIT replies").hasSize(1);
    }

    @Test
    void crash_before_commit_leaves_no_transfer_and_no_command() throws Exception {
        String from = SagaLab.newAccount();
        var response = SagaLab.post(port, SagaLab.transfer(from, SagaLab.newAccount(), 400),
                Map.of("X-Chaos", "fail-after-outbox-insert"));
        assertThat(response.statusCode()).isEqualTo(500);

        assertThat(SagaLab.count("select count(*) from outbox where payload::text like '%' || ? || '%'", from))
                .as("outbox insert rolled back with the transfer").isZero();
        assertThat(SagaLab.count("select count(*) from transfer where from_account = ?", from)).isZero();
    }

    @Test
    void invalid_amount_is_rejected_with_400() throws Exception {
        var response = SagaLab.post(port, SagaLab.transfer(SagaLab.newAccount(), SagaLab.newAccount(), 0), Map.of());
        assertThat(response.statusCode()).isEqualTo(400);
    }
}
