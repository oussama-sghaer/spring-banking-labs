package io.github.oussamasghaer.labs.l03;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Lab 03 bootstrap. The Kafka listener, idempotency and error handling are yours to build. */
@SpringBootApplication
public class PaymentsConsumerApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaymentsConsumerApplication.class, args);
    }
}
