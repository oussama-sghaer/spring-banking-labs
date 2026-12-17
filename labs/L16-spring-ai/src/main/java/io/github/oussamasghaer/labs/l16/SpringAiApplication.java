package io.github.oussamasghaer.labs.l16;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/** L16 lab application. Provided. */
@SpringBootApplication
public class SpringAiApplication {

    public static void main(String[] args) {
        SpringApplication.run(SpringAiApplication.class, args);
    }

    /** "Today" is fixed (l16.today) so that "last month" means the same thing in every run and in the eval set. */
    @Bean
    Clock clock(@Value("${l16.today}") LocalDate today) {
        return Clock.fixed(today.atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    }
}
