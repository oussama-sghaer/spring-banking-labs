package io.github.oussamasghaer.labs.l06;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.util.Map;
import java.util.UUID;

import io.lettuce.core.RedisClient;
import io.lettuce.core.api.sync.RedisCommands;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** PostgreSQL + Redis for all checks, a raw Redis connection to look inside, and HTTP helpers. */
final class RedisLab {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine");
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8.6.10-alpine").withExposedPorts(6379);

    static final RedisCommands<String, String> REDIS_CLI;
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    static {
        POSTGRES.start();
        REDIS.start();
        REDIS_CLI = RedisClient.create("redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379)).connect().sync();
    }

    private RedisLab() {
    }

    static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    static String newClient() {
        return "client-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /** Creates an account directly in PostgreSQL, as the core banking system would have. */
    static String newAccount(long balanceMinor) throws Exception {
        String id = "ACC-T-" + UUID.randomUUID().toString().substring(0, 8);
        sql("insert into account (id, balance_minor) values (?, ?)", id, balanceMinor);
        return id;
    }

    /** Changes the balance behind the application's back: only a cache can still show the old value. */
    static void setBalanceDirectly(String accountId, long balanceMinor) throws Exception {
        sql("update account set balance_minor = ? where id = ?", balanceMinor, accountId);
    }

    static long balanceInDatabase(String accountId) throws Exception {
        try (var c = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var s = c.prepareStatement("select balance_minor from account where id = ?")) {
            s.setString(1, accountId);
            try (var r = s.executeQuery()) {
                r.next();
                return r.getLong(1);
            }
        }
    }

    private static void sql(String sql, Object... params) throws Exception {
        try (var c = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
                var s = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                s.setObject(i + 1, params[i]);
            }
            s.executeUpdate();
        }
    }

    static HttpResponse<String> getBalance(int port, String client, String accountId) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/accounts/" + accountId + "/balance"))
                .header("X-Client-Id", client).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    static HttpResponse<String> deposit(int port, String client, String accountId, long amountMinor, Map<String, String> headers)
            throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/accounts/" + accountId + "/deposits"))
                .header("Content-Type", "application/json").header("X-Client-Id", client)
                .POST(HttpRequest.BodyPublishers.ofString("{\"amountMinor\":" + amountMinor + "}"));
        headers.forEach(builder::header);
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
