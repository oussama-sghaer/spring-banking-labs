package io.github.oussamasghaer.labs.l01;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("L01 steps 2-3: GitLab CI and Jenkins pipelines")
class GitlabAndJenkinsCheck {

    @Test
    @SuppressWarnings("unchecked")
    void gitlab_should_have_build_test_and_quality_stages() {
        Map<String, Object> ci = LabFiles.yaml(LabFiles.ROOT.resolve(".gitlab-ci.yml"));
        assertThat((List<String>) ci.get("stages")).contains("build", "test", "quality");
    }

    @Test
    void gitlab_should_publish_junit_reports_and_cache_gradle() {
        String ci = LabFiles.text(LabFiles.ROOT.resolve(".gitlab-ci.yml"));
        assertThat(ci).contains("junit:").contains("cache:").contains("eclipse-temurin:21");
    }

    @Test
    void jenkinsfile_should_be_declarative_with_three_stages_and_reports() {
        String jf = LabFiles.text(LabFiles.LAB.resolve("Jenkinsfile"));
        assertThat(jf).contains("pipeline {").contains("agent")
                .containsPattern("stage\\(['\"]Build['\"]\\)")
                .containsPattern("stage\\(['\"]Test['\"]\\)")
                .containsPattern("stage\\(['\"]Quality['\"]\\)")
                .contains("junit").contains("post {");
    }
}
