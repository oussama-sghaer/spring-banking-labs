package io.github.oussamasghaer.labs.l11;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.jayway.jsonpath.JsonPath;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import org.bson.Document;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.utility.DockerImageName;

/** MongoDB and Elasticsearch for all checks (one each per run), asset paths, and readers for your read models. */
final class ReadModelLab {

    static final String DATABASE = "readmodels";
    static final Path ASSETS = Path.of("assets").toAbsolutePath();

    static final MongoDBContainer MONGO = new MongoDBContainer("mongo:8.0.40");
    @SuppressWarnings("resource")
    static final ElasticsearchContainer ELASTIC = new ElasticsearchContainer(
            DockerImageName.parse("elasticsearch:9.5.7").asCompatibleSubstituteFor("docker.elastic.co/elasticsearch/elasticsearch"))
            .withEnv("xpack.security.enabled", "false")        // test container only
            .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
            .withStartupTimeout(Duration.ofMinutes(3));

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final MongoClient MONGO_CLIENT;

    static {
        MONGO.start();
        ELASTIC.start();
        MONGO_CLIENT = MongoClients.create(MONGO.getConnectionString());
    }

    private ReadModelLab() {
    }

    static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", () -> MONGO.getConnectionString() + "/" + DATABASE);
        registry.add("spring.elasticsearch.uris", () -> "http://" + ELASTIC.getHttpHostAddress());
        registry.add("lab.events-file", () -> ASSETS.resolve("events.jsonl").toString());
        registry.add("lab.index-mapping", () -> ASSETS.resolve("transactions-index.json").toString());
    }

    static MongoDatabase db() {
        return MONGO_CLIENT.getDatabase(DATABASE);
    }

    /** account_view as accountId -> "customerId,iban,balanceMinor,transactionCount" (expected-accounts.csv column order). */
    static Map<String, String> accountViews() {
        Map<String, String> views = new TreeMap<>();
        for (Document d : db().getCollection("account_view").find()) {
            views.put(d.getString("_id"), d.get("customerId") + "," + d.get("iban") + ","
                    + ((Number) d.get("balanceMinor")).longValue() + "," + ((Number) d.get("transactionCount")).intValue());
        }
        return views;
    }

    static Map<String, String> expectedAccountViews() throws Exception {
        Map<String, String> views = new TreeMap<>();
        for (String[] f : csv("expected-accounts.csv")) {
            views.put(f[0], f[1] + "," + f[2] + "," + f[3] + "," + f[4]);
        }
        return views;
    }

    /** statement_line as lineId -> "accountId,amountMinor,reversed". */
    static Map<String, String> statementLines() {
        Map<String, String> lines = new TreeMap<>();
        for (Document d : db().getCollection("statement_line").find()) {
            lines.put(d.getString("_id"), d.get("accountId") + "," + ((Number) d.get("amountMinor")).longValue() + ","
                    + d.getBoolean("reversed"));
        }
        return lines;
    }

    static List<String[]> csv(String name) throws Exception {
        List<String> lines = Files.readAllLines(ASSETS.resolve(name), StandardCharsets.UTF_8);
        List<String[]> rows = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) {
            rows.add(line.split(",", -1));
        }
        return rows;
    }

    /** POST /projections/rebuild; returns eventsApplied. */
    static int rebuild(int port) throws Exception {
        var response = send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/projections/rebuild"))
                .POST(HttpRequest.BodyPublishers.noBody()).build());
        assertThat(response.statusCode()).as("POST /projections/rebuild: " + response.body()).isEqualTo(200);
        return JsonPath.read(response.body(), "$.eventsApplied");
    }

    /** POST /projections/events with an NDJSON file from assets/; returns eventsApplied. */
    static int apply(int port, String assetFile) throws Exception {
        var response = send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/projections/events"))
                .header("Content-Type", "application/x-ndjson")
                .POST(HttpRequest.BodyPublishers.ofFile(ASSETS.resolve(assetFile))).build());
        assertThat(response.statusCode()).as("POST /projections/events: " + response.body()).isEqualTo(200);
        return JsonPath.read(response.body(), "$.eventsApplied");
    }

    /** GET /api/v1/transactions/search; returns the response body (checked for 200). */
    static String search(int port, String q, String accountId) throws Exception {
        String url = "http://localhost:" + port + "/api/v1/transactions/search?size=100&q=" + URLEncoder.encode(q, StandardCharsets.UTF_8)
                + (accountId.isEmpty() ? "" : "&accountId=" + accountId);
        var response = send(HttpRequest.newBuilder(URI.create(url)).header("Accept", "application/json").GET().build());
        assertThat(response.statusCode()).as("GET " + url + ": " + response.body()).isEqualTo(200);
        return response.body();
    }

    /** GET a path of the app; asserts the status and returns the body. */
    static String getJson(int port, String path, int expectedStatus) throws Exception {
        var response = send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Accept", "application/json").GET().build());
        assertThat(response.statusCode()).as("GET " + path + ": " + response.body()).isEqualTo(expectedStatus);
        return response.body();
    }

    /** Number of documents in the Elasticsearch index "transactions", read directly from Elasticsearch. */
    static long indexedDocuments() throws Exception {
        var response = send(HttpRequest.newBuilder(URI.create("http://" + ELASTIC.getHttpHostAddress() + "/transactions/_count"))
                .GET().build());
        assertThat(response.statusCode()).as("index 'transactions' in Elasticsearch: " + response.body()).isEqualTo(200);
        return ((Number) JsonPath.read(response.body(), "$.count")).longValue();
    }

    private static HttpResponse<String> send(HttpRequest request) throws Exception {
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
