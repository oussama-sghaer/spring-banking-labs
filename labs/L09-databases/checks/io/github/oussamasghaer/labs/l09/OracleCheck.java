package io.github.oussamasghaer.labs.l09;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Date;
import java.sql.Types;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.oracle.OracleContainer;

/** Oracle Database 23ai Free (gvenzl image, about 2 GB of RAM, first start about 30-60 s). */
@DisplayName("L09: Oracle Free")
@Tag("oracle")
@Testcontainers
class OracleCheck extends TransactionRepositoryContract {

    @Container
    static final OracleContainer DB = new OracleContainer("gvenzl/oracle-free:23.26.4-slim-faststart");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DB::getJdbcUrl);
        registry.add("spring.datasource.username", DB::getUsername);
        registry.add("spring.datasource.password", DB::getPassword);
    }

    @Override
    JdbcDatabaseContainer<?> database() {
        return DB;
    }

    /** The PL/SQL procedure your Flyway migration creates (EXERCISE.md "The contract"). */
    @Test
    void the_plsql_procedure_returns_the_monthly_credits_and_debits() throws Exception {
        String account = newAccount();
        book(account, account + "-1", "2026-02-01T00:00:00Z", 10_000);
        book(account, account + "-2", "2026-02-14T12:00:00Z", -2_500);
        book(account, account + "-3", "2026-02-28T23:59:59.999Z", -500);
        book(account, account + "-4", "2026-03-01T00:00:00Z", 99_999);   // next month: not counted
        book(account, account + "-5", "2026-01-31T23:59:59Z", 88_888);   // previous month: not counted

        try (var c = connection(); var call = c.prepareCall("{call monthly_totals(?, ?, ?, ?)}")) {
            call.setString(1, account);
            call.setDate(2, Date.valueOf("2026-02-01"));
            call.registerOutParameter(3, Types.NUMERIC);
            call.registerOutParameter(4, Types.NUMERIC);
            call.execute();
            assertThat(call.getLong(3)).as("p_credits_minor").isEqualTo(10_000);
            assertThat(call.getLong(4)).as("p_debits_minor (positive)").isEqualTo(3_000);
        }
    }
}
