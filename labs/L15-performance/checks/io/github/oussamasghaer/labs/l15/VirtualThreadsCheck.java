package io.github.oussamasghaer.labs.l15;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * L15 checks 1-3: the blocking statement endpoint must serve far more concurrent requests than the 20 Tomcat threads,
 * by running on virtual threads that are never pinned. The test JVM gives virtual threads 4 carrier threads, and the
 * core call takes 500 ms here so that server-side waiting dominates the client's connection set-up time.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "l15.core.latency-ms=500")
class VirtualThreadsCheck {

    @LocalServerPort
    int port;

    @Test
    @DisplayName("1. requests run on virtual threads")
    void requests_run_on_virtual_threads() throws Exception {
        assertThat(Load.get(port, "/api/v1/runtime")).as("GET /api/v1/runtime").contains("\"virtual\":true");
    }

    @Test
    @DisplayName("2. 200 concurrent statement requests (500 ms core call each) finish in under 3 s with 20 Tomcat threads")
    void blocking_endpoint_scales_past_the_tomcat_pool() throws Exception {
        Load.concurrent(port, 50);                                    // warm-up
        Load.Result result = Load.concurrent(port, 200);
        assertThat(result.failed()).as("failed requests").isZero();
        assertThat(result.wallMillis())
                .as("wall time for 200 requests that each wait 500 ms on the core (20 platform threads need >= 5000 ms;"
                        + " pinned virtual threads on 4 carriers need >= 25000 ms)")
                .isLessThan(3_000);
    }

    @Test
    @DisplayName("3. no virtual thread is pinned under load (JFR jdk.VirtualThreadPinned)")
    void no_virtual_thread_is_pinned_under_load() throws Exception {
        assertThat(Load.get(port, "/api/v1/runtime")).as("pinning only matters once virtual threads are on (check 1)")
                .contains("\"virtual\":true");
        Path file = Path.of("build/perf/pinning-check.jfr");
        Files.createDirectories(file.getParent());
        try (Recording recording = new Recording()) {
            recording.enable("jdk.VirtualThreadPinned").withThreshold(Duration.ofMillis(10)).withStackTrace();
            recording.start();
            Load.concurrent(port, 40);
            recording.stop();
            recording.dump(file);
        }
        List<RecordedEvent> pinned = RecordingFile.readAllEvents(file);
        assertThat(pinned)
                .as("jdk.VirtualThreadPinned events (open %s with JDK Mission Control or `jfr print --events jdk.VirtualThreadPinned`); first stack: %s",
                        file, pinned.isEmpty() ? "-" : pinned.getFirst().getStackTrace())
                .isEmpty();
    }
}
