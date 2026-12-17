// L16: Spring AI. Natural-language search over synthetic transactions with a local model (Ollama, no paid key),
// one read-only tool, a guard that refuses write requests, and an eval set with a pass threshold.
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

dependencies {
    implementation(platform("org.springframework.ai:spring-ai-bom:2.1.0"))   // checked on 2026-12-17
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.ai:spring-ai-starter-model-ollama")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The exercise checks live in checks/ and run with the normal test task. They use a scripted stub model:
// no Ollama, no network.
sourceSets {
    test { java.srcDir("checks") }
}

tasks.test {
    inputs.dir("eval")   // check 7 reads eval/results.json: rerun when it changes
}

// Runs the eval set against the model configured in application.yml (Ollama must be running): EXERCISE step 6.
tasks.register<org.springframework.boot.gradle.tasks.run.BootRun>("eval") {
    group = "verification"
    description = "Scores the search against eval/search-eval.jsonl and writes eval/results.json"
    mainClass = "io.github.oussamasghaer.labs.l16.SpringAiApplication"
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = projectDir
    args("--spring.profiles.active=eval", "--spring.main.web-application-type=none")
}
