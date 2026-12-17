package io.github.oussamasghaer.labs.l10;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

/** API style 4: Jakarta EE JAX-RS on Open Liberty. Runs build/liberty/ledger.war with liberty/server.xml. */
class JakartaRestCheck {

    static final String IMAGE = "icr.io/appcafe/open-liberty:26.0.0.11-full-java21-openj9-ubi-minimal";
    static final Path WAR = Path.of("build/liberty/ledger.war");

    @SuppressWarnings("resource")
    static final GenericContainer<?> LIBERTY = new GenericContainer<>(IMAGE)
            .withCopyFileToContainer(MountableFile.forHostPath(Path.of("liberty/server.xml")), "/config/server.xml")
            .withExposedPorts(9080)
            .waitingFor(Wait.forLogMessage(".*CWWKF0011I.*", 1).withStartupTimeout(Duration.ofMinutes(4)));

    @BeforeAll
    static void startLiberty() {
        assertThat(WAR).as("build/liberty/ledger.war missing: run ./gradlew :L10-api-styles:jakartaWar").exists();
        LIBERTY.withCopyFileToContainer(MountableFile.forHostPath(WAR), "/config/apps/ledger.war");
        if (!LIBERTY.isRunning()) {
            LIBERTY.start();
        }
    }

    @Test
    void balance_resource_answers_on_open_liberty() throws Exception {
        var response = ApiLab.get(url("/ledger/api/accounts/ACC-000004/balance"), "application/json");

        assertThat(response.statusCode()).as(response.body() + "\nLiberty log tail:\n" + logTail()).isEqualTo(200);
        String json = response.body();
        assertThat((String) JsonPath.read(json, "$.accountId")).isEqualTo("ACC-000004");
        assertThat(((Number) JsonPath.read(json, "$.balanceMinor")).longValue())
                .isEqualTo(ApiLab.expected().get("ACC-000004").balanceMinor());
        assertThat((String) JsonPath.read(json, "$.currency")).isEqualTo("EUR");
    }

    @Test
    void unknown_account_is_404() throws Exception {
        assertThat(ApiLab.get(url("/ledger/api/accounts/ACC-000002/balance"), "application/json").statusCode())
                .as("a known account must answer 200 first, so 404 means 'unknown', not 'no resource'").isEqualTo(200);
        assertThat(ApiLab.get(url("/ledger/api/accounts/ACC-999999/balance"), "application/json").statusCode()).isEqualTo(404);
    }

    private static String url(String path) {
        return "http://" + LIBERTY.getHost() + ":" + LIBERTY.getMappedPort(9080) + path;
    }

    private static String logTail() {
        String logs = LIBERTY.getLogs();
        return logs.substring(Math.max(0, logs.length() - 2000));
    }
}
