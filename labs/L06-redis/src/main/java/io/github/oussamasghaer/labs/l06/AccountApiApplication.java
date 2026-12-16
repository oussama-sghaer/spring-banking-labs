package io.github.oussamasghaer.labs.l06;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Lab 06 bootstrap. The balance cache, the rate limiter and the idempotency-key store are yours to build. */
@SpringBootApplication
public class AccountApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(AccountApiApplication.class, args);
    }
}
