package io.github.oussamasghaer.labs.l09;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

@DisplayName("L09: MySQL")
@Tag("mysql")
@Testcontainers
class MySqlCheck extends TransactionRepositoryContract {

    @Container
    static final MySQLContainer DB = new MySQLContainer("mysql:9.7.4");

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

    /** 100,000 rows over 2,000 accounts, then MySQL's EXPLAIN must name an index and not scan the table. */
    @Test
    void the_statement_query_uses_an_index_after_tuning() throws Exception {
        try (var c = connection(); var s = c.createStatement()) {
            s.execute("create table if not exists l09_digits (d int)");   // a helper table: MySQL cannot join a temporary table to itself
            s.execute("delete from l09_digits");
            s.execute("insert into l09_digits values (0),(1),(2),(3),(4),(5),(6),(7),(8),(9)");
            s.execute("""
                    insert into transactions (transaction_id, account_id, booked_at, amount_minor, currency, description)
                    select concat('EXPLAIN-', i), concat('ACC-X', lpad(i % 2000, 6, '0')),
                           timestamp('2025-01-01') + interval (i % 730) day + interval (i % 86400) second,
                           (i % 50000) - 25000, 'EUR', 'load'
                    from (select a.d + 10*b.d + 100*c.d + 1000*e.d + 10000*f.d as i
                          from l09_digits a, l09_digits b, l09_digits c, l09_digits e, l09_digits f) n""");
            s.execute("drop table l09_digits");
            s.execute("analyze table transactions");
            try (var r = s.executeQuery("""
                    explain format=traditional select transaction_id, booked_at, amount_minor, description from transactions
                    where account_id = 'ACC-X000042' and booked_at >= '2026-01-01 00:00:00' and booked_at < '2026-02-01 00:00:00'
                    order by booked_at desc, transaction_id desc""")) {
                r.next();
                assertThat(r.getString("type")).as("EXPLAIN type (ALL = full table scan)").isNotEqualTo("ALL");
                assertThat(r.getString("key")).as("EXPLAIN key: the index MySQL chose").isNotNull().isNotEqualTo("PRIMARY");
            }
        }
    }
}
