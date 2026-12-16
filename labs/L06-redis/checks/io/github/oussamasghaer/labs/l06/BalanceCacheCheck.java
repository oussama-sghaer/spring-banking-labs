package io.github.oussamasghaer.labs.l06;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@DisplayName("L06: cache-aside balance in Redis, evicted on write")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BalanceCacheCheck {

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        RedisLab.register(registry);
    }

    private long balance(String client, String account) throws Exception {
        var response = RedisLab.getBalance(port, client, account);
        assertThat(response.statusCode()).as("GET balance -> " + response.body()).isEqualTo(200);
        return ((Number) JsonPath.read(response.body(), "$.balanceMinor")).longValue();
    }

    @Test
    void second_read_is_served_from_redis() throws Exception {
        String client = RedisLab.newClient();
        String account = RedisLab.newAccount(100_000);
        assertThat(balance(client, account)).isEqualTo(100_000);

        RedisLab.setBalanceDirectly(account, 999_999);
        assertThat(balance(client, account)).as("second read must come from the cache, not PostgreSQL").isEqualTo(100_000);

        long ttl = RedisLab.REDIS_CLI.ttl("balance:" + account);
        assertThat(ttl).as("TTL of Redis key balance:" + account + " (-2 = missing, -1 = no expiry)").isBetween(1L, 600L);
    }

    @Test
    void a_deposit_through_the_api_evicts_the_cached_balance() throws Exception {
        String client = RedisLab.newClient();
        String account = RedisLab.newAccount(100_000);
        assertThat(balance(client, account)).isEqualTo(100_000);

        var deposit = RedisLab.deposit(port, client, account, 2_500, Map.of("Idempotency-Key", UUID.randomUUID().toString()));
        assertThat(deposit.statusCode()).as(deposit.body()).isEqualTo(201);

        assertThat(balance(client, account)).as("no stale balance after a write").isEqualTo(102_500);
    }

    @Test
    void unknown_account_is_404_and_is_not_cached() throws Exception {
        String client = RedisLab.newClient();
        assertThat(balance(client, RedisLab.newAccount(1))).as("a known account first").isEqualTo(1);
        var response = RedisLab.getBalance(port, client, "ACC-UNKNOWN-1");
        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(RedisLab.REDIS_CLI.exists("balance:ACC-UNKNOWN-1")).isZero();
    }
}
