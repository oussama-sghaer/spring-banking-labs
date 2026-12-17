package io.github.oussamasghaer.labs.l10.reactive;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;

/**
 * Lab 10 bootstrap, reactive side (port 8086): the WebFlux endpoints and the GraphQL controller are yours to build
 * in this package. Reactive is forced because the servlet starter is on the classpath too (for SoapApplication).
 */
@SpringBootApplication
public class ReactiveApiApplication {

    public static void main(String[] args) {
        new SpringApplicationBuilder(ReactiveApiApplication.class)
                .web(WebApplicationType.REACTIVE)
                .properties("server.port=8086")
                .run(args);
    }
}
