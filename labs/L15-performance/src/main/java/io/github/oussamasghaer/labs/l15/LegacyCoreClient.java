package io.github.oussamasghaer.labs.l15;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Talks to the "legacy core banking system". Each call opens a connection whose query takes about
 * {@code l15.core.latency-ms} (default 100 ms) and returns a synthetic statement. Provided code, but yours to tune.
 */
@Component
public class LegacyCoreClient {

    private final long latencyMs;

    public LegacyCoreClient(@Value("${l15.core.latency-ms:100}") long latencyMs) {
        this.latencyMs = latencyMs;
    }

    public List<StatementLine> fetchStatement(String accountId) {
        return new LegacyConnection(latencyMs).query(accountId);
    }

    /** Synthetic, deterministic statement lines for an account (no real data). */
    static List<StatementLine> syntheticLines(String accountId) {
        Random random = new Random(accountId.hashCode());
        List<StatementLine> lines = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            lines.add(new StatementLine("2026-11-%02d".formatted(i + 1), random.nextLong(-50_000, 80_000), "EUR"));
        }
        return lines;
    }

    public record StatementLine(String bookingDate, long amountMinor, String currency) {
    }

    /** Like many old JDBC drivers and SDKs, a connection guards its socket with a monitor. */
    static final class LegacyConnection {

        private final long latencyMs;

        LegacyConnection(long latencyMs) {
            this.latencyMs = latencyMs;
        }

        synchronized List<StatementLine> query(String accountId) {
            sleep(latencyMs);                      // the network round trip to the core system
            return syntheticLines(accountId);
        }

        private static void sleep(long ms) {
            try {
                Thread.sleep(ms);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while waiting for the core system", e);
            }
        }
    }
}
