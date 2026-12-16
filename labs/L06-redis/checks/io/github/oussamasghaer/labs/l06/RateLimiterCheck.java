package io.github.oussamasghaer.labs.l06;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@DisplayName("L06: fixed-window rate limiter in Redis (20 requests per client per 60 s)")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RateLimiterCheck {

    static final int LIMIT = 20;

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        RedisLab.register(registry);
    }

    @Test
    void request_21_of_a_client_is_rejected_with_429_and_retry_after() throws Exception {
        String account = RedisLab.newAccount(10_000);
        String client = RedisLab.newClient();
        for (int i = 1; i <= LIMIT; i++) {
            assertThat(RedisLab.getBalance(port, client, account).statusCode()).as("request %d of %d", i, LIMIT).isEqualTo(200);
        }
        var rejected = RedisLab.getBalance(port, client, account);
        assertThat(rejected.statusCode()).as("request %d", LIMIT + 1).isEqualTo(429);
        assertThat(rejected.headers().firstValue("Retry-After")).as("Retry-After header in seconds").isPresent()
                .hasValueSatisfying(v -> assertThat(Integer.parseInt(v)).isBetween(1, 60));
    }

    @Test
    void the_limit_is_per_client() throws Exception {
        String account = RedisLab.newAccount(10_000);
        String busy = RedisLab.newClient();
        for (int i = 0; i <= LIMIT; i++) {
            RedisLab.getBalance(port, busy, account);
        }
        assertThat(RedisLab.getBalance(port, busy, account).statusCode()).isEqualTo(429);
        assertThat(RedisLab.getBalance(port, RedisLab.newClient(), account).statusCode()).as("another client").isEqualTo(200);
    }

    @Test
    void the_counter_lives_in_redis_and_expires_with_the_window() throws Exception {
        String account = RedisLab.newAccount(10_000);
        String client = RedisLab.newClient();
        RedisLab.getBalance(port, client, account);

        var keys = RedisLab.REDIS_CLI.keys("ratelimit:" + client + "*");
        assertThat(keys).as("a Redis key starting with ratelimit:<clientId>").isNotEmpty();
        long ttl = RedisLab.REDIS_CLI.ttl(keys.get(0));
        assertThat(ttl).as("TTL of " + keys.get(0) + " (seconds); -1 means it never expires").isBetween(1L, 60L);
    }
}
