package io.github.oussamasghaer.labs.l01;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.module.ModuleDescriptor.Version;

import org.apache.commons.text.StringSubstitutor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("L01 steps 4-5: SonarQube and OWASP Dependency-Check")
class QualityGateCheck {

    private final String build = LabFiles.text(LabFiles.LAB.resolve("build.gradle.kts"));

    @Test
    void should_configure_sonarqube_with_a_project_key() {
        assertThat(build).contains("org.sonarqube").contains("sonar.projectKey");
    }

    @Test
    void should_fail_the_build_on_high_severity_vulnerabilities() {
        assertThat(build).contains("org.owasp.dependencycheck").containsPattern("failBuildOnCVSS\\s*=\\s*[0-7](\\.\\d+)?f?");
    }

    @Test
    void should_no_longer_ship_text4shell_vulnerable_commons_text() {
        String version = StringSubstitutor.class.getPackage().getImplementationVersion();
        assertThat(version).as("commons-text version on the classpath").isNotNull();
        assertThat(Version.parse(version)).as("CVE-2022-42889 is fixed from 1.10.0")
                .isGreaterThanOrEqualTo(Version.parse("1.10.0"));
    }
}
