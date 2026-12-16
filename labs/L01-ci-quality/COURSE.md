# L01 — CI and code quality: course

> Read this before EXERCISE.md. Time: about 3 hours of reading and trying the small examples.
> Tools: GitHub Actions, GitLab CI, Jenkins, Gradle, SonarQube, OWASP Dependency-Check.

## 1. Why it exists

A bank cannot ship a payment service because "it works on my machine". Every change must be built,
tested and checked **the same way, automatically, before it is merged**. That is Continuous
Integration (CI). Continuous Delivery (CD) goes one step further: every change that passes CI
produces an artifact (a JAR, a Docker image) that could be deployed.

In banking this matters more than usual:

- **Regulators expect traceability.** Rules such as the EU's DORA (Digital Operational Resilience
  Act) ask banks to control and test ICT changes. A pipeline log is the evidence that tests and
  security checks ran for every change.
- **Vulnerable libraries are a top attack path.** In 2021–2022, Log4Shell and Text4Shell showed that
  one old dependency can let an attacker run code on a server. Banks scan every build for known
  vulnerabilities (CVEs) and block releases that contain critical ones.
- **Quality gates stop slow decay.** SonarQube measures bugs, code smells, duplications and test
  coverage on every change, so quality is visible in code review instead of argued about.

The service in this lab, `account-lookup`, returns LedgerFlow accounts by id or IBAN. It is small on
purpose: the subject of the lab is the **pipeline around it**, not the service.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Pipeline | The automated sequence that runs on every push: build, test, analyse, package |
| Stage / job / step | Stage = a phase (build, test, quality). Job = a unit of work on one machine. Step = one command or action inside a job |
| Runner / agent | The machine (often a container) that executes jobs. GitHub calls it a runner, Jenkins an agent |
| Trigger | The event that starts a pipeline: `push`, `pull_request`, a schedule, a manual click |
| Artifact | A file a job keeps after it ends: test reports, JARs, scan reports |
| Cache | Files reused between runs (e.g. `~/.gradle/caches`) to make builds faster |
| Quality gate | A pass/fail rule on quality metrics, e.g. "no new critical issues, coverage on new code ≥ 80%" |
| CVE | Common Vulnerabilities and Exposures: a public ID for a known vulnerability, e.g. CVE-2022-42889 |
| CVSS | Common Vulnerability Scoring System, 0–10. 7.0–8.9 is High, 9.0–10 is Critical |
| SCA | Software Composition Analysis: scanning your dependencies for known CVEs (Dependency-Check does this) |
| SAST | Static Application Security Testing: analysing your own source code (SonarQube does part of this) |
| DAST | Dynamic testing of a running app, e.g. OWASP ZAP sending attacks to HTTP endpoints |
| Least privilege | Give the pipeline only the permissions it needs, e.g. read-only access to the repository |

## 3. How it works

```mermaid
flowchart LR
    dev[Developer pushes a branch] --> trig{Trigger: push / pull request}
    trig --> build[Build: compile with Gradle]
    build --> test[Test: unit + integration, JUnit reports]
    test --> sca[SCA: OWASP Dependency-Check]
    test --> sast[SAST + coverage: SonarQube]
    sca --> gate{Quality gate}
    sast --> gate
    gate -- pass --> art[Upload artifacts and reports, allow merge]
    gate -- fail --> block[Block merge, show the report]
```

The **same idea** is written three ways in this lab, because job postings ask for all three:

| | GitHub Actions | GitLab CI | Jenkins |
|---|---|---|---|
| File | `.github/workflows/*.yml` | `.gitlab-ci.yml` at the root | `Jenkinsfile` (Groovy DSL) |
| Unit of work | `jobs:` with `steps:` | jobs grouped by `stages:` | `stages { stage('…') { steps { … } } }` |
| Reuse | Marketplace actions (`uses:`) | `include:`, templates, `extends:` | Shared libraries, plugins |
| Where it runs | GitHub-hosted or self-hosted runners | GitLab runners (often Docker) | Jenkins agents you operate |
| Typical in | Open source, startups, fintechs | Many European banks and ESNs (self-hosted GitLab) | Large banks with long-lived infrastructure |

### Gradle in CI

`./gradlew` (the wrapper) downloads the exact Gradle version pinned in
`gradle/wrapper/gradle-wrapper.properties`, so CI and your laptop use the same build tool. In this
repository each lab is a Gradle project; `./gradlew :L01-ci-quality:build` compiles, runs tests and
assembles only this lab.

### OWASP Dependency-Check

The Gradle plugin `org.owasp.dependencycheck` lists every JAR on the classpath, identifies it (by
name, version and hash) and compares it with the NIST National Vulnerability Database (NVD). The task
`dependencyCheckAnalyze` writes an HTML/JSON report. With `failBuildOnCVSS = 7.0f` the build fails
when any dependency has a vulnerability scored 7 or more.

The first run downloads the whole NVD (slow, several minutes). An **NVD API key** makes this much
faster; it is free from https://nvd.nist.gov/developers/request-an-api-key. Never commit it: pass it
as an environment variable / CI secret (`NVD_API_KEY`).

### SonarQube

SonarQube is a server that stores analyses. The Gradle plugin `org.sonarqube` runs the analysis
locally and sends results to the server (`sonar.host.url`), authenticated with a token. The server
applies the quality gate and shows issues per file. Coverage comes from a JaCoCo XML report, so the
build must run tests with the `jacoco` plugin first.

## 4. Annotated examples

### 4.1 A minimal GitHub Actions workflow

```yaml
name: payments-ci
on:                     # triggers
  push:
    branches: [main]
  pull_request:
permissions:            # least privilege for the GITHUB_TOKEN
  contents: read
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4            # get the code
      - uses: actions/setup-java@v4          # install a JDK
        with:
          distribution: temurin
          java-version: 21
      - uses: gradle/actions/setup-gradle@v4 # Gradle caching done right
      - run: ./gradlew build                 # compile + test
      - if: always()                         # keep reports even when tests fail
        uses: actions/upload-artifact@v4
        with:
          name: test-reports
          path: build/reports/tests
```

What to notice: `if: always()` keeps the reports when the build fails (that is exactly when you need
them). Pin actions to a major version (`@v4`); security-sensitive teams pin to a commit SHA.

### 4.2 The same build in GitLab CI

```yaml
stages: [build, test, quality]

default:
  image: eclipse-temurin:21-jdk     # every job runs in this container
  cache:
    key: gradle
    paths: [.gradle/caches, .gradle/wrapper]

variables:
  GRADLE_USER_HOME: "$CI_PROJECT_DIR/.gradle"   # so the cache paths above are used

compile:
  stage: build
  script: ./gradlew assemble

unit-tests:
  stage: test
  script: ./gradlew test
  artifacts:
    when: always
    reports:
      junit: "**/build/test-results/test/*.xml" # GitLab shows failures in the merge request
```

### 4.3 The same build in Jenkins (declarative pipeline)

```groovy
pipeline {
    agent { docker { image 'eclipse-temurin:21-jdk' } }
    options { timeout(time: 20, unit: 'MINUTES') }
    stages {
        stage('Build') { steps { sh './gradlew assemble' } }
        stage('Test')  { steps { sh './gradlew test' } }
    }
    post {
        always { junit '**/build/test-results/test/*.xml' }  // publish reports in every case
    }
}
```

### 4.4 Gradle plugins for quality

```kotlin
plugins {
    jacoco
    id("org.sonarqube") version "7.6.0.18749"
    id("org.owasp.dependencycheck") version "13.1.0"
}

dependencyCheck {
    failBuildOnCVSS = 7.0f                       // High and Critical fail the build
    nvd { apiKey = System.getenv("NVD_API_KEY") }
}

sonar {
    properties {
        property("sonar.projectKey", "spring-banking-labs-l01")
        property("sonar.coverage.jacoco.xmlReportPaths", "build/reports/jacoco/test/jacocoTestReport.xml")
    }
}

tasks.jacocoTestReport { reports { xml.required = true } }
```

### 4.5 Why Text4Shell is dangerous (the vulnerability planted in this lab)

`StringSubstitutor` in commons-text 1.5–1.9 interpolates special lookups by default, for example
`${script:javascript:...}` or `${url:...}`. If user input reaches the template, an attacker can run
code on the server. Version 1.10.0 disabled those lookups by default. The lab's
`StatementLabelFormatter` uses commons-text 1.9, so Dependency-Check must flag CVE-2022-42889 (CVSS
9.8, Critical), and you fix it by upgrading.

## 5. Common mistakes

- **Secrets in YAML.** Tokens (Sonar, NVD) go in CI secrets/variables, read via environment variables.
- **Default token permissions.** Without `permissions:`, the GitHub token may have write access. Use `contents: read` unless a job needs more.
- **Reports lost on failure.** Upload artifacts with `if: always()` / `when: always`.
- **Slow pipelines.** No Gradle cache; running the NVD download on every run without an API key or cache.
- **Ignoring the scanner.** Suppressing a CVE "because it is a false positive" without a written reason. Dependency-Check supports a suppression file: every entry should explain why.
- **Gate on overall coverage only.** Teams gate on *new code* so legacy code does not block every change.

## 6. Interview questions

1. **What is the difference between CI, continuous delivery and continuous deployment?** CI: build and test every change automatically. Delivery: every passing change produces a deployable artifact, release is a decision. Deployment: every passing change goes to production automatically.
2. **How do you keep secrets safe in a pipeline?** Store them as CI secrets/variables, inject as environment variables, mask them in logs, never echo them, scope them to protected branches, rotate them.
3. **What does OWASP Dependency-Check do, and what are its limits?** SCA: matches dependencies against the NVD to find known CVEs. Limits: only known vulnerabilities, false positives from fuzzy matching, needs NVD updates, does not find bugs in your own code.
4. **What is a quality gate?** A pass/fail rule on analysis results (e.g. no new critical issues, coverage on new code ≥ 80%) that blocks a merge or release.
5. **What is CVSS and which threshold would you fail a build on?** A 0–10 severity score. Commonly fail on ≥ 7 (High) and track lower ones; banks may fail on any Critical immediately.
6. **SAST vs DAST vs SCA?** SAST analyses source code, DAST attacks the running app, SCA scans third-party dependencies.
7. **How do you speed up a slow Gradle pipeline?** Cache dependencies and the wrapper, use the build cache, run only affected modules, parallelise test jobs, avoid re-downloading the NVD.
8. **Why pin GitHub Actions versions, and to what?** Supply-chain safety: an action is third-party code. Pin to a major tag at least, a commit SHA for strict security.
9. **What is least privilege in CI?** The pipeline token and runners get only the permissions the job needs (read-only by default).
10. **Jenkins vs GitHub Actions vs GitLab CI?** Same concepts. Jenkins is self-operated and plugin-based (common in big banks), GitLab CI is integrated with self-hosted GitLab (common in European ESNs), GitHub Actions is integrated with GitHub and its marketplace.

## 7. Further reading (in this order)

1. GitHub Actions — Building and testing Java with Gradle: https://docs.github.com/en/actions/use-cases-and-examples/building-and-testing/building-and-testing-java-with-gradle
2. GitLab CI/CD YAML reference (stages, cache, artifacts:reports:junit): https://docs.gitlab.com/ci/yaml/
3. Jenkins — Pipeline syntax (declarative): https://www.jenkins.io/doc/book/pipeline/syntax/
4. OWASP Dependency-Check Gradle plugin: https://dependency-check.github.io/DependencyCheck/dependency-check-gradle/
5. SonarQube — Gradle scanner: https://docs.sonarsource.com/sonarqube-server/analyzing-source-code/scanners/sonarscanner-for-gradle/
6. CVE-2022-42889 (Text4Shell) advisory: https://nvd.nist.gov/vuln/detail/CVE-2022-42889
