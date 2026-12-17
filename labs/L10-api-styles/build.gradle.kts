// L10: one account-query domain served four ways. Spring side: a reactive app (WebFlux + GraphQL) and a
// servlet app (Spring-WS SOAP). Jakarta side: a JAX-RS WAR built from src/jakarta and run on Open Liberty.
// You add spring-boot-starter-graphql, spring-boot-starter-webservices and wsdl4j in EXERCISE.md step 1.
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

val jakarta: SourceSet by sourceSets.creating

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webflux")   // ReactiveApiApplication
    implementation("org.springframework.boot:spring-boot-starter-webmvc")    // SoapApplication (Spring-WS needs a servlet container)

    // Jakarta EE 11 Web Profile API (checked on Maven Central 2026-12-17). Open Liberty provides the implementation.
    "jakartaCompileOnly"("jakarta.platform:jakarta.jakartaee-web-api:11.0.0")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter:2.0.5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// build/liberty/ledger.war = your JAX-RS classes + assets/accounts.csv and transactions.csv (classpath root).
// A WAR is a zip with WEB-INF/classes, so a plain Zip task is enough and keeps the Spring Boot plugin out of the Jakarta build.
val jakartaWar by tasks.registering(Zip::class) {
    archiveFileName = "ledger.war"
    destinationDirectory = layout.buildDirectory.dir("liberty")
    from(jakarta.output) { into("WEB-INF/classes") }
    from("assets") { include("accounts.csv", "transactions.csv"); into("WEB-INF/classes") }
}

// The exercise checks live in checks/ and run with the normal test task (Docker must be running).
sourceSets {
    test { java.srcDir("checks") }
}

tasks.test {
    dependsOn(jakartaWar)
}
