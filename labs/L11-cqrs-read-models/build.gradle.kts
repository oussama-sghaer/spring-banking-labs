// L11: CQRS read models. An event stream (assets/events.jsonl) is projected into MongoDB (account and statement
// views) and Elasticsearch (transaction search). You add the MongoDB and Elasticsearch starters in EXERCISE.md step 1.
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.mongodb:mongodb-driver-sync")        // the checks read your MongoDB collections directly
    testImplementation("org.testcontainers:testcontainers-mongodb:2.0.5")
    testImplementation("org.testcontainers:testcontainers-elasticsearch:2.0.5")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter:2.0.5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The exercise checks live in checks/ and run with the normal test task (Docker must be running).
sourceSets {
    test { java.srcDir("checks") }
}
