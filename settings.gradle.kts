rootProject.name = "spring-banking-labs"

// Each lab under labs/ becomes a Gradle project once it has its own build file,
// so labs that are still only a course (no code yet) do not break the build.
file("labs").listFiles()
    ?.filter { it.isDirectory && it.resolve("build.gradle.kts").exists() }
    ?.sortedBy { it.name }
    ?.forEach { lab ->
        include(lab.name)
        project(":${lab.name}").projectDir = lab
    }
