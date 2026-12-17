package io.github.oussamasghaer.labs.l15;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Lab 15 app (provided): a statement API in front of a slow legacy core system. You tune it, you do not rewrite it. */
@SpringBootApplication
public class PerformanceApplication {

    public static void main(String[] args) {
        SpringApplication.run(PerformanceApplication.class, args);
    }
}
