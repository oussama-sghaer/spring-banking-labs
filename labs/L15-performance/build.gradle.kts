// L15: performance. A statement API that waits on a slow "legacy core" call, a 20-thread Tomcat pool, and the
// tools to measure it: k6 (open-model load), JFR (pinning, hotspots) and virtual threads.
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter:2.0.5")   // runs your k6 script in grafana/k6
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The exercise checks live in checks/ and run with the normal test task (Docker must be running).
sourceSets {
    test { java.srcDir("checks") }
}

tasks.test {
    // Four carrier threads for virtual threads, whatever the PC: makes pinning visible in the checks
    // (a pinned virtual thread blocks its carrier, so at most 4 slow calls run at once).
    jvmArgs("-Djdk.virtualThreadScheduler.parallelism=4")
    maxHeapSize = "1g"
}
