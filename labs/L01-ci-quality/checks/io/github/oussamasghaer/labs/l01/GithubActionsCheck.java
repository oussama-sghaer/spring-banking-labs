package io.github.oussamasghaer.labs.l01;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("L01 step 1: GitHub Actions workflow")
class GithubActionsCheck {

    private static final Path WORKFLOW = LabFiles.ROOT.resolve(".github/workflows/l01-ci.yml");

    @SuppressWarnings("unchecked")
    private Stream<Map<String, Object>> allSteps() {
        var jobs = (Map<String, Map<String, Object>>) LabFiles.yaml(WORKFLOW).get("jobs");
        assertThat(jobs).as("workflow must define jobs").isNotEmpty();
        return jobs.values().stream().flatMap(job -> LabFiles.steps(job).stream());
    }

    private boolean anyStep(String key, String fragment) {
        return allSteps().anyMatch(s -> String.valueOf(s.getOrDefault(key, "")).contains(fragment));
    }

    @Test
    void should_run_on_push_and_pull_request() {
        // SnakeYAML reads the bare key `on` as boolean true (YAML 1.1), so accept both keys.
        var workflow = LabFiles.yaml(WORKFLOW);
        Object triggers = workflow.containsKey("on") ? workflow.get("on") : workflow.get(true);
        assertThat(String.valueOf(triggers)).contains("push").contains("pull_request");
    }

    @Test
    void should_limit_token_permissions_to_read() {
        assertThat(String.valueOf(LabFiles.yaml(WORKFLOW).get("permissions"))).contains("contents=read");
    }

    @Test
    void should_checkout_and_set_up_java_21() {
        assertThat(anyStep("uses", "actions/checkout@")).as("checkout step").isTrue();
        assertThat(allSteps().anyMatch(s -> String.valueOf(s.get("uses")).startsWith("actions/setup-java@")
                && String.valueOf(s.get("with")).contains("java-version=21"))).as("setup-java with 21").isTrue();
    }

    @Test
    void should_build_and_test_the_lab_with_gradle() {
        assertThat(anyStep("run", ":L01-ci-quality:build")).isTrue();
    }

    @Test
    void should_scan_dependencies_and_upload_reports() {
        assertThat(anyStep("run", "dependencyCheckAnalyze")).as("OWASP Dependency-Check step").isTrue();
        assertThat(anyStep("uses", "actions/upload-artifact@")).as("reports uploaded").isTrue();
    }
}
