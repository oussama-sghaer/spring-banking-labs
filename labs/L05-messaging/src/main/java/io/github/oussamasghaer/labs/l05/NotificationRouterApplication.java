package io.github.oussamasghaer.labs.l05;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Lab 05 bootstrap. The RabbitMQ topology, the listeners, the JMS endpoint and the integration flow are yours to build. */
@SpringBootApplication
public class NotificationRouterApplication {

    public static void main(String[] args) {
        SpringApplication.run(NotificationRouterApplication.class, args);
    }
}
