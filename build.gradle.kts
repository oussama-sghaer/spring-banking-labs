// Shared conventions for every lab: Java 21 toolchain and JUnit 5.
// Each lab adds the Spring Boot plugin and its own dependencies in labs/<lab>/build.gradle.kts.
subprojects {
    apply(plugin = "java")

    extensions.configure<JavaPluginExtension> {
        toolchain.languageVersion.set(JavaLanguageVersion.of(21))
    }

    repositories { mavenCentral() }

    tasks.withType<Test>().configureEach { useJUnitPlatform() }
}
