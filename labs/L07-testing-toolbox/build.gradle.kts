// L07: the testing toolbox. You add JDBC, Flyway and PostgreSQL in EXERCISE.md step 1, then write the
// Mockito unit tests, the Testcontainers repository test and the Cucumber step definitions yourself.
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")

    // JUnit 6, AssertJ and Mockito come with spring-boot-starter-test.
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.postgresql:postgresql")
    testImplementation("org.testcontainers:testcontainers-postgresql:2.0.5")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter:2.0.5")
    // Cucumber 8.1.0 (checked on Maven Central 2026-12-17), run by the JUnit Platform suite engine.
    testImplementation("io.cucumber:cucumber-java:8.1.0")
    testImplementation("io.cucumber:cucumber-spring:8.1.0")
    testImplementation("io.cucumber:cucumber-junit-platform-engine:8.1.0")
    testImplementation("org.junit.platform:junit-platform-suite")
    testImplementation(libs.archunit.junit5)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The exercise checks live in checks/, the Gherkin scenarios in features/; both run with the normal
// test task (Docker must be running). Your own tests go in src/test/java as usual.
sourceSets {
    test {
        java.srcDir("checks")
        resources.srcDir("features")
    }
}
