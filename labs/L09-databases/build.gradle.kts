// L09: one transaction repository on PostgreSQL, MySQL, SQL Server and Oracle Free. You add JDBC,
// Flyway (or Liquibase) and the four drivers in EXERCISE.md step 1.
plugins {
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spring.dependency.management)
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter:2.0.5")
    testImplementation("org.testcontainers:testcontainers-postgresql:2.0.5")
    testImplementation("org.testcontainers:testcontainers-mysql:2.0.5")
    testImplementation("org.testcontainers:testcontainers-mssqlserver:2.0.5")
    testImplementation("org.testcontainers:testcontainers-oracle-free:2.0.5")
    // Drivers for the checks' own SQL (EXPLAIN, the PL/SQL call); versions managed by Spring Boot.
    testImplementation("org.postgresql:postgresql")
    testImplementation("com.mysql:mysql-connector-j")
    testImplementation("com.microsoft.sqlserver:mssql-jdbc")
    testImplementation("com.oracle.database.jdbc:ojdbc11")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The exercise checks live in checks/ and run with the normal test task (Docker must be running).
sourceSets {
    test { java.srcDir("checks") }
}

// SQL Server is optional (its image needs you to accept Microsoft's licence) and off by default.
// One database at a time saves RAM: ./gradlew :L09-databases:test -Pdb=oracle (postgres, mysql, sqlserver, oracle).
tasks.test {
    useJUnitPlatform {
        val db = findProperty("db") as String?
        if (db != null) includeTags(db) else excludeTags("sqlserver")   // SQL Server is optional: opt in with -Pdb=sqlserver
    }
}
