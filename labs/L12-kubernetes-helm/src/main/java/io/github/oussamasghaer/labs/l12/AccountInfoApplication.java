package io.github.oussamasghaer.labs.l12;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.LivenessState;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lab 12 workload (PROVIDED, not part of the exercise): the app you deploy. It reads its greeting from the
 * environment (your ConfigMap), checks that a secret file is mounted (your Secret), exposes Spring Boot's
 * liveness/readiness probes, and has admin switches the checks use to break a probe on one pod.
 */
@SpringBootApplication
@RestController
public class AccountInfoApplication {

    private final ApplicationEventPublisher events;
    private final String greeting;
    private final Path secretFile;

    public AccountInfoApplication(ApplicationEventPublisher events, @Value("${GREETING:hello from the default}") String greeting,
                                  @Value("${lab.secret-file:/etc/account-info/secret/api-key}") String secretFile) {
        this.events = events;
        this.greeting = greeting;
        this.secretFile = Path.of(secretFile);
    }

    public static void main(String[] args) {
        SpringApplication.run(AccountInfoApplication.class, args);
    }

    /** What the checks read: which pod answered, the ConfigMap value, and whether the Secret is mounted (never its value). */
    @GetMapping("/api/v1/info")
    public Map<String, Object> info() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("pod", System.getenv().getOrDefault("HOSTNAME", "local"));
        info.put("greeting", greeting);
        info.put("secretMounted", Files.isReadable(secretFile));
        info.put("secretInEnvironment", System.getenv().values().stream().anyMatch(v -> v.startsWith("lab12-")));
        info.put("maxHeapMb", Runtime.getRuntime().maxMemory() / (1024 * 1024));
        info.put("availableProcessors", Runtime.getRuntime().availableProcessors());
        info.put("uptimeMs", ManagementFactory.getRuntimeMXBean().getUptime());
        return info;
    }

    /** Readiness goes DOWN: Kubernetes must stop sending traffic to this pod (not restart it). */
    @PostMapping("/admin/readiness/refuse")
    public Map<String, String> refuseTraffic() {
        AvailabilityChangeEvent.publish(events, this, ReadinessState.REFUSING_TRAFFIC);
        return Map.of("readiness", "REFUSING_TRAFFIC");
    }

    @PostMapping("/admin/readiness/accept")
    public Map<String, String> acceptTraffic() {
        AvailabilityChangeEvent.publish(events, this, ReadinessState.ACCEPTING_TRAFFIC);
        return Map.of("readiness", "ACCEPTING_TRAFFIC");
    }

    /** Liveness goes DOWN: Kubernetes must restart this container. */
    @PostMapping("/admin/liveness/break")
    public Map<String, String> breakLiveness() {
        AvailabilityChangeEvent.publish(events, this, LivenessState.BROKEN);
        return Map.of("liveness", "BROKEN");
    }

    /** Burns CPU for the given time: drive the HPA (stretch, needs metrics-server). */
    @GetMapping("/api/v1/burn")
    public Map<String, Object> burn(@RequestParam(defaultValue = "200") long ms) {
        long end = System.nanoTime() + Math.min(ms, 2_000) * 1_000_000;
        long x = 0;
        while (System.nanoTime() < end) {
            x += System.nanoTime() % 7;
        }
        return Map.of("burnedMs", ms, "noise", x % 10);
    }
}
