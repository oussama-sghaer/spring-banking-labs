package io.github.oussamasghaer.labs.l05;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import jakarta.jms.Message;
import jakarta.jms.Session;
import jakarta.jms.TextMessage;
import org.apache.activemq.artemis.jms.client.ActiveMQConnectionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@DisplayName("L05: RabbitMQ routing and redelivery, a JMS round trip, a Spring Integration flow")
@SpringBootTest
class NotificationRoutingCheck {

    static final String EVENTS = "payments.events";
    static final String NOTIFICATIONS = "customer.notifications";

    @Autowired
    ApplicationContext context;

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        MessagingLab.register(registry);
    }

    @Test
    void topic_exchange_routes_every_payment_event_to_the_audit_queue() throws Exception {
        String booked = MessagingLab.newPaymentId();
        String rejected = MessagingLab.newPaymentId();
        MessagingLab.publish(EVENTS, "payment.booked.sepa", MessagingLab.paymentEvent(booked, "BOOKED", null));
        MessagingLab.publish(EVENTS, "payment.rejected.instant", MessagingLab.paymentEvent(rejected, "REJECTED", "INSTANT_LIMIT"));

        assertThat(MessagingLab.await("audit.all", booked, 1)).as("audit.all bound with payment.#").hasSize(1);
        assertThat(MessagingLab.await("audit.all", rejected, 1)).hasSize(1);
    }

    @Test
    void only_rejected_payments_become_customer_notifications() throws Exception {
        String booked = MessagingLab.newPaymentId();
        String rejected = MessagingLab.newPaymentId();
        MessagingLab.publish(EVENTS, "payment.booked.sepa", MessagingLab.paymentEvent(booked, "BOOKED", null));
        MessagingLab.publish(EVENTS, "payment.rejected.sepa", MessagingLab.paymentEvent(rejected, "REJECTED", "DAILY_LIMIT"));

        var email = MessagingLab.await("notify.email", rejected, 1);
        assertThat(email).as("notification for the rejected payment on notify.email").hasSize(1);
        String notification = MessagingLab.body(email.get(0));
        assertThat((String) JsonPath.read(notification, "$.customerId")).isEqualTo("CUS-00042");
        assertThat((String) JsonPath.read(notification, "$.text")).contains(rejected).contains("DAILY_LIMIT");
        assertThat(MessagingLab.read("notify.email", b -> b.contains(booked), l -> false, Duration.ofSeconds(3)))
                .as("no notification for a booked payment (routing key payment.rejected.*)").isEmpty();
    }

    @Test
    void fanout_exchange_copies_each_notification_to_email_and_push() throws Exception {
        String rejected = MessagingLab.newPaymentId();
        MessagingLab.publish(EVENTS, "payment.rejected.swift", MessagingLab.paymentEvent(rejected, "REJECTED", "DAILY_LIMIT"));

        var email = MessagingLab.await("notify.email", rejected, 1);
        var push = MessagingLab.await("notify.push", rejected, 1);
        assertThat(email).hasSize(1);
        assertThat(push).hasSize(1);
        assertThat((String) JsonPath.read(MessagingLab.body(push.get(0)), "$.notificationId"))
                .as("same notification fanned out to " + NOTIFICATIONS)
                .isEqualTo(JsonPath.read(MessagingLab.body(email.get(0)), "$.notificationId"));
    }

    @Test
    void poison_event_is_dead_lettered_after_the_delivery_limit() throws Exception {
        String marker = "POISON-" + UUID.randomUUID();
        MessagingLab.publish(EVENTS, "payment.rejected.sepa", "this is not json " + marker);

        var dead = MessagingLab.read("notifications.rejected.dlq", b -> b.contains(marker), l -> !l.isEmpty(), Duration.ofSeconds(40));
        assertThat(dead).as("poison event in notifications.rejected.dlq").hasSize(1);
        @SuppressWarnings("unchecked")
        var deaths = (List<Map<String, Object>>) dead.get(0).getProps().getHeaders().get("x-death");
        assertThat(deaths).as("x-death header set by the broker").isNotEmpty();
        assertThat(String.valueOf(deaths.get(0).get("reason"))).as("dead-lettered by the broker's delivery limit, not by a manual publish")
                .isEqualTo("delivery_limit");

        String queue = MessagingLab.queueInfo("notifications.rejected");
        assertThat((String) JsonPath.read(queue, "$.type")).isEqualTo("quorum");
        assertThat(((Number) JsonPath.read(queue, "$.arguments['x-delivery-limit']")).intValue()).isEqualTo(3);
    }

    @Test
    void jms_request_reply_round_trip_on_artemis() throws Exception {
        String correlationId = UUID.randomUUID().toString();
        var factory = new ActiveMQConnectionFactory(MessagingLab.ARTEMIS.getBrokerUrl(), MessagingLab.ARTEMIS.getUser(),
                MessagingLab.ARTEMIS.getPassword());
        try (var connection = factory.createConnection()) {
            connection.start();
            Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
            var replyTo = session.createTemporaryQueue();
            TextMessage request = session.createTextMessage("""
                    {"customerId":"CUS-00007","text":"Your card ending 4242 was blocked (%s)"}""".formatted(correlationId));
            request.setJMSCorrelationID(correlationId);
            request.setJMSReplyTo(replyTo);
            session.createProducer(session.createQueue("notifications.commands")).send(request);

            Message reply = session.createConsumer(replyTo).receive(15_000);
            assertThat(reply).as("reply on JMSReplyTo from notifications.commands").isNotNull();
            assertThat(reply.getJMSCorrelationID()).isEqualTo(correlationId);
            assertThat((String) JsonPath.read(((TextMessage) reply).getText(), "$.status")).isEqualTo("QUEUED");
        }
        assertThat(MessagingLab.await("notify.email", correlationId, 1)).as("the command became a notification on RabbitMQ").hasSize(1);
    }

    @Test
    void spring_integration_flow_forwards_sms_notifications_to_jms() throws Exception {
        Class<?> flowType;
        try {
            flowType = Class.forName("org.springframework.integration.dsl.IntegrationFlow");
        } catch (ClassNotFoundException e) {
            throw new AssertionError("Spring Integration is not on the classpath (EXERCISE step 1)", e);
        }
        assertThat(context.getBeanNamesForType(flowType)).as("an IntegrationFlow bean").isNotEmpty();

        String rejected = MessagingLab.newPaymentId();
        MessagingLab.publish(EVENTS, "payment.rejected.instant", MessagingLab.paymentEvent(rejected, "REJECTED", "INSTANT_LIMIT"));

        var factory = new ActiveMQConnectionFactory(MessagingLab.ARTEMIS.getBrokerUrl(), MessagingLab.ARTEMIS.getUser(),
                MessagingLab.ARTEMIS.getPassword());
        try (var connection = factory.createConnection()) {
            connection.start();
            Session session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
            var consumer = session.createConsumer(session.createQueue("sms.outbound"));
            TextMessage sms = null;
            long end = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < end) {
                Message m = consumer.receive(1_000);
                if (m instanceof TextMessage t && t.getText().contains(rejected)) {
                    sms = t;
                    break;
                }
            }
            assertThat(sms).as("SMS for the rejected payment on JMS queue sms.outbound").isNotNull();
            assertThat(sms.getText()).startsWith("LedgerFlow: ").hasSizeLessThanOrEqualTo(160);
            assertThat(sms.getStringProperty("customerId")).isEqualTo("CUS-00042");
        }
    }
}
