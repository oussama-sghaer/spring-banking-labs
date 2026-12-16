package io.github.oussamasghaer.labs.l05;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.activemq.ArtemisContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.DockerImageName;

/** RabbitMQ + Artemis for all checks, plus raw AMQP helpers: the checks publish and read without Spring. */
final class MessagingLab {

    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.4.2-management-alpine");
    static final ArtemisContainer ARTEMIS = new ArtemisContainer(
            DockerImageName.parse("apache/artemis:2.57.0-alpine").asCompatibleSubstituteFor("apache/activemq-artemis"));

    private static final Connection CONNECTION;
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    static {
        RABBIT.start();
        ARTEMIS.start();
        try {
            var factory = new ConnectionFactory();
            factory.setHost(RABBIT.getHost());
            factory.setPort(RABBIT.getAmqpPort());
            factory.setUsername(RABBIT.getAdminUsername());
            factory.setPassword(RABBIT.getAdminPassword());
            CONNECTION = factory.newConnection("l05-checks");
        } catch (Exception e) {
            throw new IllegalStateException("cannot connect to RabbitMQ", e);
        }
    }

    private MessagingLab() {
    }

    static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
        registry.add("spring.artemis.mode", () -> "native");
        registry.add("spring.artemis.broker-url", ARTEMIS::getBrokerUrl);
        registry.add("spring.artemis.user", ARTEMIS::getUser);
        registry.add("spring.artemis.password", ARTEMIS::getPassword);
    }

    static String newPaymentId() {
        return "PAY-T-" + UUID.randomUUID().toString().substring(0, 8);
    }

    static String paymentEvent(String paymentId, String status, String reason) {
        return """
                {"paymentId":"%s","customerId":"CUS-00042","debtorAccount":"ACC-000101","amountMinor":12345,"currency":"EUR","status":"%s","reason":%s}"""
                .formatted(paymentId, status, reason == null ? "null" : "\"" + reason + "\"");
    }

    /** Publishes to an exchange your app must have declared; a missing exchange fails with a clear message. */
    static void publish(String exchange, String routingKey, String body) throws IOException {
        try (Channel channel = CONNECTION.createChannel()) {
            try {
                channel.exchangeDeclarePassive(exchange);
            } catch (IOException e) {
                throw new AssertionError("exchange '" + exchange + "' is not declared (your app declares the topology)", e);
            }
            channel.basicPublish(exchange, routingKey, new AMQP.BasicProperties.Builder()
                    .contentType("application/json").deliveryMode(2).build(), body.getBytes(StandardCharsets.UTF_8));
        } catch (java.util.concurrent.TimeoutException e) {
            throw new IOException(e);
        }
    }

    /** Reads (and acks) messages from a queue until {@code until} holds or the timeout ends; keeps those that match. */
    static List<GetResponse> read(String queue, Predicate<String> match, Predicate<List<GetResponse>> until, Duration timeout)
            throws Exception {
        List<GetResponse> found = new ArrayList<>();
        try (Channel channel = CONNECTION.createChannel()) {
            try {
                channel.queueDeclarePassive(queue);
            } catch (IOException e) {
                throw new AssertionError("queue '" + queue + "' is not declared (your app declares the topology)", e);
            }
            Instant end = Instant.now().plus(timeout);
            while (Instant.now().isBefore(end) && !until.test(found)) {
                GetResponse r = channel.basicGet(queue, true);
                if (r == null) {
                    Thread.sleep(100);
                } else if (match.test(body(r))) {
                    found.add(r);
                }
            }
        }
        return found;
    }

    static List<GetResponse> await(String queue, String contains, int count) throws Exception {
        return read(queue, b -> b.contains(contains), l -> l.size() >= count, Duration.ofSeconds(20));
    }

    static String body(GetResponse r) {
        return new String(r.getBody(), StandardCharsets.UTF_8);
    }

    /** Queue definition from the management API (arguments, type). */
    static String queueInfo(String queue) throws Exception {
        String auth = Base64.getEncoder().encodeToString((RABBIT.getAdminUsername() + ":" + RABBIT.getAdminPassword()).getBytes());
        var response = HTTP.send(HttpRequest.newBuilder(URI.create(RABBIT.getHttpUrl() + "/api/queues/%2F/" + queue))
                .header("Authorization", "Basic " + auth).GET().build(), HttpResponse.BodyHandlers.ofString());
        return response.statusCode() == 200 ? response.body() : "{}";
    }
}
