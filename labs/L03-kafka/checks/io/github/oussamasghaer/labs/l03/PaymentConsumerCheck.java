package io.github.oussamasghaer.labs.l03;

import static io.github.oussamasghaer.labs.l03.KafkaLab.BOOKED;
import static io.github.oussamasghaer.labs.l03.KafkaLab.DEAD_LETTER;
import static io.github.oussamasghaer.labs.l03.KafkaLab.REJECTED;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@DisplayName("L03: payment consumer on Kafka")
@SpringBootTest
class PaymentConsumerCheck {

    private static final Duration WAIT = Duration.ofSeconds(20);

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registry) {
        KafkaLab.register(registry);
    }

    private static boolean about(String json, String paymentId) {
        try {
            return paymentId.equals(JsonPath.read(json, "$.paymentId"));
        } catch (RuntimeException notJson) {
            return false;
        }
    }

    @Test
    void valid_payment_is_booked_once_keyed_by_debit_account() throws Exception {
        String id = KafkaLab.newPaymentId();
        KafkaLab.send("ACC-000001", KafkaLab.event(id, "ACC-000001", "INT-CLEARING", 12_500));

        var booked = KafkaLab.read(BOOKED, r -> about(r.value(), id), l -> !l.isEmpty(), WAIT);
        assertThat(booked).as("a payments.booked event for " + id).hasSize(1);
        assertThat(booked.get(0).key()).isEqualTo("ACC-000001");
        assertThat((Integer) JsonPath.read(booked.get(0).value(), "$.amountMinor")).isEqualTo(12_500);
        assertThat((String) JsonPath.read(booked.get(0).value(), "$.bookedAt")).isNotBlank();
    }

    @Test
    void duplicate_delivery_is_booked_only_once() throws Exception {
        String id = KafkaLab.newPaymentId();
        String event = KafkaLab.event(id, "ACC-000002", "INT-CLEARING", 900);
        for (int i = 0; i < 3; i++) {
            KafkaLab.send("ACC-000002", event);
        }
        KafkaLab.read(BOOKED, r -> about(r.value(), id), l -> !l.isEmpty(), WAIT);
        var booked = KafkaLab.read(BOOKED, r -> about(r.value(), id), l -> false, Duration.ofSeconds(5));
        assertThat(booked).as("same paymentId delivered 3 times").hasSize(1);
    }

    @Test
    void business_rule_violation_is_rejected_with_a_reason_not_dead_lettered() throws Exception {
        String id = KafkaLab.newPaymentId();
        KafkaLab.send("ACC-000003", KafkaLab.event(id, "ACC-000003", "INT-CLEARING", 0));

        var rejected = KafkaLab.read(REJECTED, r -> about(r.value(), id), l -> !l.isEmpty(), WAIT);
        assertThat(rejected).hasSize(1);
        assertThat((String) JsonPath.read(rejected.get(0).value(), "$.reason")).isNotBlank();
        assertThat(KafkaLab.read(BOOKED, r -> about(r.value(), id), l -> false, Duration.ofSeconds(2))).isEmpty();
    }

    @Test
    void poison_message_goes_to_the_dead_letter_topic_and_the_consumer_keeps_going() throws Exception {
        String poison = "not json " + KafkaLab.newPaymentId();
        KafkaLab.send("ACC-000004", poison);
        String next = KafkaLab.newPaymentId();
        KafkaLab.send("ACC-000004", KafkaLab.event(next, "ACC-000004", "INT-CLEARING", 100));

        assertThat(KafkaLab.read(DEAD_LETTER, r -> poison.equals(r.value()), l -> !l.isEmpty(), WAIT))
                .as("the unreadable message, unchanged, on " + DEAD_LETTER).hasSize(1);
        assertThat(KafkaLab.read(BOOKED, r -> about(r.value(), next), l -> !l.isEmpty(), WAIT))
                .as("the valid message after the poison one is still booked").hasSize(1);
    }

    @Test
    void events_of_one_account_are_booked_in_the_order_they_were_requested() throws Exception {
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            String id = KafkaLab.newPaymentId();
            ids.add(id);
            KafkaLab.send("ACC-000005", KafkaLab.event(id, "ACC-000005", "INT-CLEARING", 100 + i));
        }
        var booked = KafkaLab.read(BOOKED, r -> ids.stream().anyMatch(id -> about(r.value(), id)),
                l -> l.size() >= ids.size(), WAIT);
        assertThat(booked.stream().map(r -> (String) JsonPath.read(r.value(), "$.paymentId")).toList())
                .containsExactlyElementsOf(ids);
    }
}
