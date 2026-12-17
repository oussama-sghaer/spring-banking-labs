package io.github.oussamasghaer.labs.l13;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Lab 13 bootstrap (port 8093). The payment endpoint, the FX call, the metric, the trace header and the logs are yours. */
@SpringBootApplication
public class PaymentsApplication {

    public static void main(String[] args) {
        SpringApplication.run(PaymentsApplication.class, args);
    }
}
