package io.github.oussamasghaer.labs.l04;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Predicate;

import com.jayway.jsonpath.JsonPath;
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
import org.testcontainers.postgresql.PostgreSQLContainer;

/** PostgreSQL + Kafka for all checks. The checks play the accounts service: they read commands and reply. */
final class SagaLab {

    static final String COMMANDS = "accounts.commands";
    static final String REPLIES = "accounts.replies";

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine");
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0");

    private static final KafkaProducer<String, String> PRODUCER;
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    static {
        POSTGRES.start();
        KAFKA.start();
        PRODUCER = new KafkaProducer<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.ACKS_CONFIG, "all"));
    }

    private SagaLab() {
    }

    static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
    }

    static String newAccount() {
        return "ACC-T-" + UUID.randomUUID().toString().substring(0, 8);
    }

    static HttpResponse<String> post(int port, String json, Map<String, String> headers) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/transfers"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json));
        headers.forEach(builder::header);
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    static String transfer(String from, String to, long amountMinor) {
        return """
                {"fromAccount":"%s","toAccount":"%s","amountMinor":%d,"currency":"EUR"}""".formatted(from, to, amountMinor);
    }

    static String state(int port, String transferId) throws Exception {
        var response = HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/transfers/" + transferId))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
        return response.statusCode() == 200 ? JsonPath.read(response.body(), "$.state") : "HTTP " + response.statusCode();
    }

    static String awaitState(int port, String transferId, String expected) throws Exception {
        Instant end = Instant.now().plusSeconds(20);
        String current = state(port, transferId);
        while (!expected.equals(current) && Instant.now().isBefore(end)) {
            Thread.sleep(200);
            current = state(port, transferId);
        }
        return current;
    }

    /** Replies to a command as the accounts service would. */
    static void reply(ConsumerRecord<String, String> command, String status) throws Exception {
        String value = """
                {"commandId":"%s","transferId":"%s","type":"%s","status":"%s","reason":%s}""".formatted(
                JsonPath.read(command.value(), "$.commandId"), JsonPath.read(command.value(), "$.transferId"),
                JsonPath.read(command.value(), "$.type"), status,
                "OK".equals(status) ? "null" : "\"insufficient funds\"");
        PRODUCER.send(new ProducerRecord<>(REPLIES, command.key(), value)).get();
    }

    static List<ConsumerRecord<String, String>> commands(String transferId, Predicate<List<ConsumerRecord<String, String>>> until,
            Duration timeout) {
        var props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "check-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (var consumer = new KafkaConsumer<String, String>(props)) {
            consumer.subscribe(List.of(COMMANDS));
            Instant end = Instant.now().plus(timeout);
            while (Instant.now().isBefore(end) && !until.test(found)) {
                consumer.poll(Duration.ofMillis(300)).forEach(r -> {
                    if (transferId.equals(r.key())) {
                        found.add(r);
                    }
                });
            }
        }
        return found;
    }

    static List<ConsumerRecord<String, String>> awaitCommands(String transferId, int count) {
        return commands(transferId, l -> l.size() >= count, Duration.ofSeconds(20));
    }

    static String type(ConsumerRecord<String, String> command) {
        return JsonPath.read(command.value(), "$.type");
    }

    static long count(String sql, String param) throws Exception {
        try (var c = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var s = c.prepareStatement(sql)) {
            s.setString(1, param);
            try (var r = s.executeQuery()) {
                r.next();
                return r.getLong(1);
            }
        }
    }
}
