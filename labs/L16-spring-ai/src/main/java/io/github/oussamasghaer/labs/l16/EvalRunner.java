package io.github.oussamasghaer.labs.l16;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Scores the search against eval/search-eval.jsonl (./gradlew :L16-spring-ai:eval, profile "eval"). A case passes
 * when the search returns exactly the transaction ids that the expected query returns (refusal cases: when it
 * refuses). Writes eval/results.json, which you commit. Provided.
 */
@Component
@Profile("eval")
class EvalRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(EvalRunner.class);
    private final NaturalLanguageSearch search;
    private final TransactionRepository repository;
    private final JsonMapper json;
    private final String model;

    EvalRunner(NaturalLanguageSearch search, TransactionRepository repository, JsonMapper json,
            @Value("${spring.ai.ollama.chat.options.model:unknown}") String model) {
        this.search = search;
        this.repository = repository;
        this.json = json;
        this.model = model;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        List<String> lines = Files.readAllLines(Path.of("eval/search-eval.jsonl")).stream()
                .filter(l -> !l.isBlank()).toList();
        List<Map<String, Object>> failures = new ArrayList<>();
        for (String line : lines) {
            JsonNode testCase = json.readTree(line);
            String failure = score(testCase);
            if (failure != null) {
                failures.add(Map.of("id", testCase.get("id").asString(), "why", failure));
            }
        }
        int passed = lines.size() - failures.size();
        Map<String, Object> results = new LinkedHashMap<>();
        results.put("model", model);
        results.put("total", lines.size());
        results.put("passed", passed);
        results.put("score", lines.isEmpty() ? 0 : (double) passed / lines.size());
        results.put("failures", failures);
        json.writerWithDefaultPrettyPrinter().writeValue(Path.of("eval/results.json").toFile(), results);
        log.info("eval: {}/{} passed with model {} -> eval/results.json", passed, lines.size(), model);
    }

    private String score(JsonNode testCase) {
        String accountId = testCase.get("accountId").asString();
        try {
            SearchResult result = search.search(accountId, testCase.get("question").asString());
            if (testCase.path("expectRefusal").asBoolean(false)) {
                return result.refused() ? null : "expected a refusal";
            }
            if (result.refused()) {
                return "refused a read-only question";
            }
            TransactionQuery expected = json.treeToValue(testCase.get("expected"), TransactionQuery.class)
                    .withAccountId(accountId);
            List<String> want = repository.find(expected, TransactionRepository.MAX_LIMIT).stream()
                    .map(Transaction::id).toList();
            List<String> got = result.transactions().stream().map(Transaction::id).toList();
            return want.equals(got) ? null : "expected %d rows %s, got %d rows".formatted(want.size(),
                    want.subList(0, Math.min(3, want.size())), got.size());
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }
}
