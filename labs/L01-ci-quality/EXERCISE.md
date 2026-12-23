# L01 — CI and code quality: exercise

## Goal

Put the `account-lookup` service under three CI systems (GitHub Actions, GitLab CI, Jenkins), add
SonarQube analysis and an OWASP Dependency-Check gate, find the planted Text4Shell vulnerability with
the scanner, and fix it. At the end, every push to the repository is built, tested and scanned.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Read `COURSE.md` and chapters 1 to 4 (`course/`). Chapter 5 belongs to steps 4 and 5.
- Run the service's own tests: `./gradlew :L01-ci-quality:test --tests '*Test'` (they pass).
- Run the checks: `./gradlew :L01-ci-quality:test`. 11 checks fail; your job is to make them pass.
- Optional for step 4: a free NVD API key (https://nvd.nist.gov/developers/request-an-api-key). Keep it
  out of git: set it as the environment variable `NVD_API_KEY` locally and as a repository secret on GitHub.
- For step 5: `docker compose up -d` in this folder starts SonarQube on http://localhost:9000
  (needs about 2 GB of RAM; first login admin/admin, then you must change the password).

## Steps

1. **GitHub Actions** — create `.github/workflows/l01-ci.yml` at the repository root:
   - triggers: `push` and `pull_request`; workflow-level `permissions: contents: read`;
   - steps: checkout, `actions/setup-java` with Java 21 (temurin), Gradle setup with caching,
     `./gradlew :L01-ci-quality:build`, `./gradlew :L01-ci-quality:dependencyCheckAnalyze`
     (with `NVD_API_KEY` from secrets), and `actions/upload-artifact` for test and scan reports
     (`if: always()`).
   - Checks: `GithubActionsCheck`.
2. **GitLab CI** — create `.gitlab-ci.yml` at the root with stages `build`, `test`, `quality`,
   image `eclipse-temurin:21.0.13_9-jdk-noble` (exact tag, never a floating one), a Gradle cache, JUnit reports in `artifacts:reports:junit`, and a
   quality job that runs `dependencyCheckAnalyze`. Checks: `GitlabAndJenkinsCheck`.
3. **Jenkins** — create `labs/L01-ci-quality/Jenkinsfile`: declarative pipeline, Docker agent with
   Java 21, stages `Build`, `Test`, `Quality`, and `post { always { junit ... } }`.
   Checks: `GitlabAndJenkinsCheck`.
4. **Dependency-Check** — add the `org.owasp.dependencycheck` plugin (13.1.0) to this lab's
   `build.gradle.kts` with `failBuildOnCVSS = 7.0f`. Run `./gradlew :L01-ci-quality:dependencyCheckAnalyze`
   and open `build/reports/dependency-check-report.html`: find CVE-2022-42889. Then upgrade
   `commons-text` to the current version and run the scan again. Checks: `QualityGateCheck`.
5. **SonarQube** — add the `jacoco` plugin and `org.sonarqube` (7.6.0.18749) with
   `sonar.projectKey = spring-banking-labs-l01` and the JaCoCo XML report path. Create a token in the
   local SonarQube (My Account → Security), then run
   `./gradlew :L01-ci-quality:test :L01-ci-quality:jacocoTestReport :L01-ci-quality:sonar -Dsonar.host.url=http://localhost:9000 -Dsonar.token=<token>`
   (token in your terminal only, never in a file). Look at the dashboard. Checks: `QualityGateCheck`.
6. **GitHub** — merge your pull request when the workflow is green, and see it run again on `main`.

**For this lab, use one branch for all the steps** (`chore/l01-ci`), and open the pull request already after
step 1. Commit and push after each step, and watch the run. It stays **red until step 5**: the `build` task also
runs this lab's checks, and they wait for all the steps. Look at *which* checks are still red, not only at the
color. Before the first push, make `gradlew` executable ("When the pipeline is red" in the way of working).

## Done when

- [ ] `./gradlew :L01-ci-quality:test` passes: 17 tests, 0 failures.
- [ ] The GitHub Actions run is green on your repository.
- [ ] `README.md` in this folder has your results (fill the template).
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | Where to read it |
|---|---|
| CVEs found before / after the upgrade, highest CVSS | Dependency-Check HTML report |
| SonarQube: bugs, vulnerabilities, code smells, coverage | SonarQube dashboard |
| Pipeline duration, first run vs cached run | GitHub Actions run summary |

## Stretch goals

- Run OWASP ZAP baseline (`zaproxy/action-baseline`) against the running service in GitHub Actions.
- Add a Dependency-Check suppression file with one justified suppression.
- Pin every action to a commit SHA and add Dependabot for `github-actions` and `gradle`.

## How to verify

The checks start red. Expected first failures include:
`GithubActionsCheck > should_run_on_push_and_pull_request() FAILED ... missing .github/workflows/l01-ci.yml (see EXERCISE.md)`
and `QualityGateCheck > should_no_longer_ship_text4shell_vulnerable_commons_text() FAILED`.
