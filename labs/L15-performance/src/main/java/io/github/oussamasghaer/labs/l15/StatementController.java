package io.github.oussamasghaer.labs.l15;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Provided endpoints. The report endpoint is deliberately wasteful: find out why with JFR (EXERCISE step 5). */
@RestController
public class StatementController {

    private final LegacyCoreClient core;

    public StatementController(LegacyCoreClient core) {
        this.core = core;
    }

    @GetMapping("/api/v1/accounts/{accountId}/statement")
    public Map<String, Object> statement(@PathVariable String accountId) {
        List<LegacyCoreClient.StatementLine> lines = core.fetchStatement(accountId);
        return Map.of("accountId", accountId, "lines", lines, "count", lines.size());
    }

    @GetMapping("/api/v1/runtime")
    public Map<String, Object> runtime() {
        Thread thread = Thread.currentThread();
        return Map.of("virtual", thread.isVirtual(), "thread", thread.toString(),
                "availableProcessors", Runtime.getRuntime().availableProcessors());
    }

    @GetMapping("/api/v1/accounts/{accountId}/report")
    public Map<String, Object> report(@PathVariable String accountId) {
        String csv = "";
        for (LegacyCoreClient.StatementLine line : LegacyCoreClient.syntheticLines(accountId)) {
            for (int i = 0; i < 50; i++) {
                csv = csv + line.bookingDate() + ";" + line.amountMinor() + ";" + line.currency() + "\n";
            }
        }
        long valid = csv.lines().filter(l -> Pattern.compile("^\\d{4}-\\d{2}-\\d{2};-?\\d+;[A-Z]{3}$").matcher(l).matches()).count();
        return Map.of("accountId", accountId, "rows", valid, "bytes", csv.length());
    }
}
