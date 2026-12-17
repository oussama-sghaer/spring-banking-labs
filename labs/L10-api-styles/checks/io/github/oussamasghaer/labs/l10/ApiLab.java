package io.github.oussamasghaer.labs.l10;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.test.context.DynamicPropertyRegistry;

/** Asset paths, the known answers from assets/expected.csv and a plain JDK HTTP client (no Spring test client). */
final class ApiLab {

    static final Path ASSETS = Path.of("assets").toAbsolutePath();

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private ApiLab() {
    }

    static void register(DynamicPropertyRegistry registry) {
        registry.add("lab.assets-dir", ASSETS::toString);
    }

    /** One row of assets/expected.csv. */
    record Expected(String accountId, String customerId, int transactionCount, long balanceMinor,
                    String firstTransactionId, String lastTransactionId) {
    }

    static Map<String, Expected> expected() throws IOException {
        return Files.readAllLines(ASSETS.resolve("expected.csv"), StandardCharsets.UTF_8).stream().skip(1)
                .map(line -> line.split(","))
                .map(f -> new Expected(f[0], f[1], Integer.parseInt(f[2]), Long.parseLong(f[3]), f[4], f[5]))
                .collect(Collectors.toMap(Expected::accountId, Function.identity()));
    }

    /** Transaction ids of one account in booking order (assets/transactions.csv is sorted that way). */
    static List<String> transactionIds(String accountId) throws IOException {
        return Files.readAllLines(ASSETS.resolve("transactions.csv"), StandardCharsets.UTF_8).stream().skip(1)
                .map(line -> line.split(","))
                .filter(f -> f[1].equals(accountId))
                .map(f -> f[0])
                .toList();
    }

    static HttpResponse<String> get(String url, String accept) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url)).header("Accept", accept).GET().build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    static HttpResponse<String> post(String url, String contentType, String body, Map<String, String> headers) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create(url)).header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        headers.forEach(builder::header);
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
