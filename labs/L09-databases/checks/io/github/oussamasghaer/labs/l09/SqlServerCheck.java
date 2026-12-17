package io.github.oussamasghaer.labs.l09;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mssqlserver.MSSQLServerContainer;

/**
 * SQL Server needs about 2 GB of RAM. The image's licence must be accepted by you, not by this code:
 * see EXERCISE.md "Before you start" (src/test/resources/container-license-acceptance.txt).
 */
@DisplayName("L09: SQL Server")
@Tag("sqlserver")
@Testcontainers
class SqlServerCheck extends TransactionRepositoryContract {

    @Container
    static final MSSQLServerContainer DB = new MSSQLServerContainer("mcr.microsoft.com/mssql/server:2025-CU11-ubuntu-24.04");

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
}
