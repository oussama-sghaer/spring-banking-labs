package io.github.oussamasghaer.labs.l03;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Predicate;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.kafka.KafkaContainer;

/** One Kafka broker (KRaft) for all checks, plus a raw producer and consumer that talk to it. */
final class KafkaLab {

    static final String REQUESTED = "payments.requested";
    static final String BOOKED = "payments.booked";
    static final String REJECTED = "payments.rejected";
    static final String DEAD_LETTER = "payments.requested.DLT";

    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");

    private static final KafkaProducer<String, String> PRODUCER;

    static {
        KAFKA.start();
        PRODUCER = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.ACKS_CONFIG, "all"));
    }

    private KafkaLab() {
    }

    static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    static String newPaymentId() {
        return "PAY-T-" + UUID.randomUUID().toString().substring(0, 8);
    }

    static String event(String paymentId, String debit, String credit, long amountMinor) {
        return """
                {"paymentId":"%s","debitAccount":"%s","creditAccount":"%s","amountMinor":%d,"currency":"EUR",\
                "requestedAt":"2026-03-02T10:15:30Z","channel":"SEPA_CT"}""".formatted(paymentId, debit, credit, amountMinor);
    }

    static void send(String key, String value) throws Exception {
        PRODUCER.send(new ProducerRecord<>(REQUESTED, key, value)).get();
    }

    /** Reads a topic from the start until {@code until} holds for the matching records, or the time is up. */
    static List<ConsumerRecord<String, String>> read(String topic, Predicate<ConsumerRecord<String, String>> match,
            Predicate<List<ConsumerRecord<String, String>>> until, Duration timeout) {
        var props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "check-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (var consumer = new KafkaConsumer<String, String>(props)) {
            consumer.subscribe(List.of(topic));
            Instant end = Instant.now().plus(timeout);
            while (Instant.now().isBefore(end) && !until.test(found)) {
                consumer.poll(Duration.ofMillis(300)).forEach(r -> {
                    if (match.test(r)) {
                        found.add(r);
                    }
                });
            }
        }
        return found;
    }
}
