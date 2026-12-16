package io.github.oussamasghaer.labs.l06;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@DisplayName("L06: Idempotency-Key store in Redis (24 h)")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IdempotencyKeyCheck {

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        RedisLab.register(registry);
    }

    @Test
    void same_key_returns_the_same_deposit_and_applies_it_once() throws Exception {
        String client = RedisLab.newClient();
        String account = RedisLab.newAccount(50_000);
        var key = Map.of("Idempotency-Key", UUID.randomUUID().toString());

        var first = RedisLab.deposit(port, client, account, 1_000, key);
        var second = RedisLab.deposit(port, client, account, 1_000, key);

        assertThat(first.statusCode()).as(first.body()).isEqualTo(201);
        assertThat(second.statusCode()).as(second.body()).isEqualTo(201);
        assertThat((String) JsonPath.read(second.body(), "$.depositId")).isEqualTo(JsonPath.read(first.body(), "$.depositId"));
        assertThat(second.headers().firstValue("Idempotent-Replayed")).hasValue("true");
        assertThat(RedisLab.balanceInDatabase(account)).as("deposit applied once").isEqualTo(51_000);
    }

    @Test
    void the_key_is_kept_in_redis_for_24_hours() throws Exception {
        String key = UUID.randomUUID().toString();
        var response = RedisLab.deposit(port, RedisLab.newClient(), RedisLab.newAccount(0), 700, Map.of("Idempotency-Key", key));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);

        long ttl = RedisLab.REDIS_CLI.ttl("idem:" + key);
        assertThat(ttl).as("TTL of Redis key idem:" + key + " (-2 = missing, -1 = no expiry)").isBetween(86_000L, 86_400L);
    }

    @Test
    void same_key_with_a_different_body_is_refused_with_422() throws Exception {
        String client = RedisLab.newClient();
        String account = RedisLab.newAccount(0);
        var key = Map.of("Idempotency-Key", UUID.randomUUID().toString());
        assertThat(RedisLab.deposit(port, client, account, 100, key).statusCode()).isEqualTo(201);

        assertThat(RedisLab.deposit(port, client, account, 999, key).statusCode()).isEqualTo(422);
        assertThat(RedisLab.balanceInDatabase(account)).isEqualTo(100);
    }

    @Test
    void concurrent_duplicates_apply_the_deposit_exactly_once() throws Exception {
        String client = RedisLab.newClient();
        String account = RedisLab.newAccount(0);
        var key = Map.of("Idempotency-Key", UUID.randomUUID().toString());
        List<Callable<HttpResponse<String>>> calls = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            calls.add(() -> RedisLab.deposit(port, client, account, 4_200, key));
        }
        List<Integer> statuses = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (Future<HttpResponse<String>> f : pool.invokeAll(calls)) {
                statuses.add(f.get().statusCode());
            }
        }
        assertThat(statuses).as("201 (first or replayed) or 409 (same key still in progress)").allMatch(s -> s == 201 || s == 409)
                .contains(201);
        assertThat(RedisLab.balanceInDatabase(account)).as("8 parallel requests, one deposit").isEqualTo(4_200);
    }

    @Test
    void a_deposit_without_a_key_is_refused_with_400() throws Exception {
        String account = RedisLab.newAccount(0);
        assertThat(RedisLab.deposit(port, RedisLab.newClient(), account, 100, Map.of()).statusCode()).isEqualTo(400);
    }
}
