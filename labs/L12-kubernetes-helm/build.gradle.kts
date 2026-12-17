// L12: the workload is provided (a small Spring Boot app with Kubernetes probes); the lab is the deployment around it:
// kind cluster, Helm chart, probes, resources, ConfigMap/Secret, HPA. Build the jar: ./gradlew :L12-kubernetes-helm:bootJar
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// build/libs/account-info.jar, copied into the image by Dockerfile.
tasks.bootJar {
    archiveFileName = "account-info.jar"
}
