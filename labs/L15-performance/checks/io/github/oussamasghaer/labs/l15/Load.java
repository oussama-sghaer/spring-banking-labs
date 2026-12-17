package io.github.oussamasghaer.labs.l15;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Fires N requests at once (one virtual thread each on the client side) and reports wall time and failures. */
final class Load {

    record Result(long wallMillis, int ok, int failed) {
    }

    private Load() {
    }

    static String get(int port, String path) throws Exception {
        HttpClient client = HttpClient.newHttpClient();
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
        return response.body();
    }

    static Result concurrent(int port, int requests) throws Exception {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        long start = System.nanoTime();
        List<Future<Integer>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < requests; i++) {
                String account = "ACC-%06d".formatted(i % 50 + 1);
                HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/accounts/" + account + "/statement"))
                        .timeout(Duration.ofSeconds(60)).build();
                results.add(pool.submit(() -> client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()));
            }
        }
        long wall = (System.nanoTime() - start) / 1_000_000;
        int ok = 0;
        for (Future<Integer> f : results) {
            ok += f.get() == 200 ? 1 : 0;
        }
        return new Result(wall, ok, requests - ok);
    }
}
