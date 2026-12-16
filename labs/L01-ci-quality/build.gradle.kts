// L01 subject application: a tiny account-lookup API that the CI pipelines build, test and scan.
// The commons-text version is deliberately vulnerable (CVE-2022-42889, "Text4Shell"): finding and
// fixing it with OWASP Dependency-Check is part of the exercise.
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.apache.commons:commons-text:1.9")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The exercise checks live in checks/ and run with the normal test task.
sourceSets {
    test { java.srcDir("checks") }
}
