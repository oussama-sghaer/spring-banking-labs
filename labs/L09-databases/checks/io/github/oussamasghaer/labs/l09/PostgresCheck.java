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
import org.testcontainers.postgresql.PostgreSQLContainer;

@DisplayName("L09: PostgreSQL")
@Tag("postgres")
@Testcontainers
class PostgresCheck extends TransactionRepositoryContract {

    @Container
    static final PostgreSQLContainer DB = new PostgreSQLContainer("postgres:18.7-alpine");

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

    /** 200,000 rows over 2,000 accounts, then the statement query of EXERCISE.md must use an index. */
    @Test
    void the_statement_query_uses_an_index_after_tuning() throws Exception {
        try (var c = connection(); var s = c.createStatement()) {
            s.execute("""
                    insert into transactions (transaction_id, account_id, booked_at, amount_minor, currency, description)
                    select 'EXPLAIN-' || g, 'ACC-X' || lpad((g % 2000)::text, 6, '0'),
                           timestamp '2025-01-01 00:00:00' + (g % 730) * interval '1 day' + (g % 86400) * interval '1 second',
                           (g % 50000) - 25000, 'EUR', 'load'
                    from generate_series(1, 200000) g""");
            s.execute("analyze transactions");
            String plan;
            try (var r = s.executeQuery("""
                    explain (format json) select transaction_id, booked_at, amount_minor, description from transactions
                    where account_id = 'ACC-X000042' and booked_at >= timestamp '2026-01-01 00:00:00' and booked_at < timestamp '2026-02-01 00:00:00'
                    order by booked_at desc, transaction_id desc""")) {
                r.next();
                plan = r.getString(1);
            }
            assertThat(plan).as("EXPLAIN of the statement query").doesNotContain("\"Seq Scan\"").containsPattern("\"(Index Scan|Index Only Scan|Bitmap Index Scan)\"");
        }
    }
}
