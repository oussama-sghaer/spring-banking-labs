package io.github.oussamasghaer.labs.l07.checks;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Testcontainers base class: one real PostgreSQL 18 for the whole test run (the "singleton container"
 * pattern). Started once in a static block, never stopped by hand (Ryuk removes it when the JVM exits),
 * and wired into Spring through {@link DynamicPropertySource}. Extend it from your own repository test
 * and from your Cucumber Spring configuration so every test talks to the same real database.
 */
public abstract class PostgresTestBase {

    protected static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }
}
