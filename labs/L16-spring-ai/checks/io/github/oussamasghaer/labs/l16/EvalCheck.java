package io.github.oussamasghaer.labs.l16;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** L16 check 7: the committed eval result from a real local model meets the threshold. */
class EvalCheck {

    static final double THRESHOLD = 0.8;

    @Test
    @DisplayName("7. eval/results.json: every case of the eval set run on a local model, score >= 0.8")
    void evalMeetsThreshold() throws Exception {
        Path results = Path.of("eval/results.json");
        assertThat(results).as("eval/results.json (run ./gradlew :L16-spring-ai:eval, EXERCISE step 6)").exists();
        JsonNode node = JsonMapper.builder().build().readTree(results.toFile());
        long cases = Files.readAllLines(Path.of("eval/search-eval.jsonl")).stream().filter(l -> !l.isBlank()).count();
        assertThat(node.path("total").asInt()).as("cases scored").isEqualTo((int) cases);
        assertThat(node.path("model").asString()).as("model").isNotBlank()
                .doesNotContain("choose-a-model").doesNotContainIgnoringCase("stub").isNotEqualTo("unknown");
        assertThat(node.path("score").asDouble()).as("score (failures: %s)", node.path("failures"))
                .isGreaterThanOrEqualTo(THRESHOLD);
    }
}
