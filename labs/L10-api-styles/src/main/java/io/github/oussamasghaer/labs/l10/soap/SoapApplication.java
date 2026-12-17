package io.github.oussamasghaer.labs.l10.soap;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;

/**
 * Lab 10 bootstrap, SOAP side (port 8087): the Spring-WS endpoint for src/main/resources/ws/balance.wsdl is yours to
 * build in this package. Servlet is forced because Spring-WS runs on a servlet container, not on WebFlux.
 */
@SpringBootApplication
public class SoapApplication {

    public static void main(String[] args) {
        new SpringApplicationBuilder(SoapApplication.class)
                .web(WebApplicationType.SERVLET)
                .properties("server.port=8087")
                .run(args);
    }
}
