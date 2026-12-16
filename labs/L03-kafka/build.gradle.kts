// L03: a Kafka payment consumer. You add spring-boot-starter-kafka in EXERCISE.md step 1.
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.apache.kafka:kafka-clients")
    testImplementation("org.testcontainers:testcontainers-kafka:2.0.5")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter:2.0.5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The exercise checks live in checks/ and run with the normal test task (Docker must be running).
sourceSets {
    test { java.srcDir("checks") }
}
