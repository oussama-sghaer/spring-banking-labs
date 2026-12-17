// L13: observability. Metrics (Micrometer -> Prometheus -> Grafana), traces (OpenTelemetry -> Collector -> Jaeger) and
// logs (ECS JSON file -> Logstash -> Elasticsearch) for one small payment API. You add the observability
// dependencies in EXERCISE.md step 1. The checks need the stack: docker compose up -d --wait (in this folder).
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The exercise checks live in checks/ and run with the normal test task (Docker and the compose stack must be running).
sourceSets {
    test { java.srcDir("checks") }
}
