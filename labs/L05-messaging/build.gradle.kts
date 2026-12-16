// L05: RabbitMQ routing, a JMS queue on ActiveMQ Artemis and one Spring Integration flow. You add
// spring-boot-starter-amqp, -artemis and -integration in EXERCISE.md step 1.
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("com.rabbitmq:amqp-client")
    testImplementation("org.apache.activemq:artemis-jakarta-client")
    testImplementation("org.testcontainers:testcontainers-rabbitmq:2.0.5")
    testImplementation("org.testcontainers:testcontainers-activemq:2.0.5")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter:2.0.5")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The exercise checks live in checks/ and run with the normal test task (Docker must be running).
sourceSets {
    test { java.srcDir("checks") }
}
