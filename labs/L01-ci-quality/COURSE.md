# L01 — CI and code quality: course

> Start here. About 2 h 15 of reading, plus the time you spend breaking things on purpose.
> No previous knowledge of Spring Boot or pipelines is needed. You do need basic Java.

## The story

You join a team that owns a small Spring Boot service, `account-lookup`. It finds a bank account by id or by
IBAN. It works. But there is no pipeline, nobody knows how good the code is, and one of its libraries has a
famous security hole. By the end of the lab, every change is built, tested and scanned automatically.

You cannot protect a service you do not understand. So the first chapters explain the service itself, and
then we build the machinery around it.

## The chapters

| # | Chapter | After it you can | Time |
|---|---|---|---|
| 1 | [What happens when you press Run](course/01-how-spring-boot-starts.md) | Explain beans, injection and the "bean not found" error | 20 min |
| 2 | [The REST controller, line by line](course/02-your-first-rest-controller.md) | Follow one request from `curl` to Java and back | 30 min |
| 3 | [Tests that tell you why](course/03-tests-that-tell-you-why.md) | Read the lab's tests, and spot a useless one | 20 min |
| 4 | [The pipeline](course/04-the-pipeline.md) | Write the same pipeline for GitHub, GitLab and Jenkins | 35 min |
| | *Do steps 1 to 3 of [EXERCISE.md](EXERCISE.md)* | | |
| 5 | [Trust nobody's code, including yours](course/05-scanning-and-quality.md) | Read a vulnerability report and a SonarQube dashboard | 30 min |
| | *Do steps 4 to 6 of [EXERCISE.md](EXERCISE.md)* | | |

## How to use it

- **Predict first.** When you see a question, answer it before you open the hidden part. A wrong guess teaches
  more than a right answer you only read.
- **The examples are about a café**, and the exercise is about a bank. This is on purpose: you can learn the
  idea here, and you still have to build the solution yourself.
- **Do not read all five chapters in one evening.** One or two, then use them.
- Every output shown in these chapters was produced by running the code with the versions used in this
  repository.

## Interview questions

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

## Further reading (in this order)

1. GitHub Actions — Building and testing Java with Gradle: https://docs.github.com/en/actions/use-cases-and-examples/building-and-testing/building-and-testing-java-with-gradle
2. GitLab CI/CD YAML reference (stages, cache, artifacts:reports:junit): https://docs.gitlab.com/ci/yaml/
3. Jenkins — Pipeline syntax (declarative): https://www.jenkins.io/doc/book/pipeline/syntax/
4. OWASP Dependency-Check Gradle plugin: https://dependency-check.github.io/DependencyCheck/dependency-check-gradle/
5. SonarQube — Gradle scanner: https://docs.sonarsource.com/sonarqube-server/analyzing-source-code/scanners/sonarscanner-for-gradle/
6. CVE-2022-42889 (Text4Shell) advisory: https://nvd.nist.gov/vuln/detail/CVE-2022-42889
