# Chapter 5: Trust nobody's code, including yours

> 30 minutes. Two tools: one checks the code you downloaded, the other checks the code you wrote.

## 5.1 You wrote 1% of your application

This service has five small classes. The JAR it produces is more than 20 MB. Where does the rest come from?

```bash
./gradlew :L01-ci-quality:dependencies --configuration runtimeClasspath
```

You asked for two libraries. Those asked for others, which asked for others. These are **transitive
dependencies**: the friends your friends brought to the party. You did not invite them, but they are in your
house, and they run with the same rights as your own code.

## 5.2 How a vulnerability gets its name

| Term | Meaning | Example |
|---|---|---|
| CVE | The public id of one known vulnerability | CVE-2022-42889 |
| NVD | The US database that lists and describes them | nvd.nist.gov |
| CVSS | A severity score from 0 to 10 | 9.8 = critical |
| SCA | Software Composition Analysis: comparing your libraries with that database | OWASP Dependency-Check |

| Score | Severity | A reasonable reaction |
|---|---|---|
| 9.0 to 10 | Critical | Stop and fix it now |
| 7.0 to 8.9 | High | Block the release |
| 4.0 to 6.9 | Medium | Plan the fix |
| 0.1 to 3.9 | Low | Fix it with the next update |

## 5.3 The bug planted in this lab

Look at `StatementLabelFormatter`. It fills a template using a library called commons-text:

```java
new StringSubstitutor(values).replace("${type} - ${iban}");   // "CURRENT - LU2599..."
```

Useful and harmless. But the library can do more. In another mode, it understands special prefixes:
`${date:...}`, `${file:...}`, `${url:...}`, `${dns:...}`, `${script:...}`. In versions **1.5 to 1.9**, the
dangerous ones (`url`, `dns`, `script`) were switched on by default.

We ran the same three lines with both versions. `secret.txt` contains `TOP SECRET`:

```java
String fromTheUser = "${url:UTF-8:file:///C:/temp/secret.txt}";
StringSubstitutor.createInterpolator().replace(fromTheUser);
```

| Version | Result |
|---|---|
| 1.9 | `TOP SECRET` |
| 1.10.0 | `${url:UTF-8:file:///C:/temp/secret.txt}` (nothing happened) |

A piece of *text* from a user just read a file on the server. With `${script:...}`, on a Java runtime that
includes a script engine, the text can run commands. That is remote code execution, and the reason for a score
of 9.8. People called it **Text4Shell**.

**Now the interesting question: is *our* service vulnerable?** Compare the two calls above carefully.

<details><summary>Answer</summary>

Our formatter uses `new StringSubstitutor(values)`, which only looks in the map. We tested it: with version
1.9 and the same attack text, it returns the text unchanged. The dangerous mode is `createInterpolator()`,
which our code does not call.

So the vulnerable library is **present**, but the vulnerable path is **not reachable**. Do you still
upgrade? **Yes**:

- It costs one line.
- Next month, a colleague may use the interpolator, with no idea of the history.
- The scanner cannot see the difference. It will stay red, and people get used to ignoring red.

But when there are forty findings and one day to fix them, "can it be reached?" tells you where to start.
Saying this in an interview shows that you think, and do not only run tools.
</details>

## 5.4 OWASP Dependency-Check

The Gradle plugin makes a list of every library, compares it with the NVD, and writes a report.

```kotlin
plugins {
    id("org.owasp.dependencycheck") version "13.1.0"
}

dependencyCheck {
    failBuildOnCVSS = 9.0f                      // the café only stops for Critical
    nvd { apiKey = System.getenv("NVD_API_KEY") }
}
```

- **`failBuildOnCVSS` is the important line.** Without it you have a report, and a report nobody must read is
  a report nobody reads. With it, the build stops. The right number for a bank is in the exercise.
- **The first run is slow**, because it downloads the database. Minutes, not seconds. A free API key makes it
  much faster.
- **It makes mistakes.** It recognises libraries partly by name, so it can confuse two of them: a *false
  positive*. You may silence a finding in a "suppression file", but always write down *why*.

**How to read the report:** open `build/reports/dependency-check-report.html`, go to the first library with a
high score, and look for two things: which version is affected, and which version fixes it. The second one is
your work order.

## 5.5 SonarQube: a reviewer that never sleeps

Dependency-Check looks at other people's code. **SonarQube** reads yours:

| It reports | Example |
|---|---|
| Bug | A value that can be `null` is used without a check |
| Vulnerability | A password written in the code |
| Code smell | A method of 150 lines. It works, but nobody wants to touch it |
| Duplication | The same 20 lines in three places |
| Coverage | How much of the code the tests execute |

It has two parts, and beginners often miss the second one. The **scanner** runs in your Gradle build and
collects information. The **server** (here in Docker, on port 9000) stores it and shows the dashboard. No
server, no dashboard.

```mermaid
flowchart LR
    A["./gradlew test"] -->|"JaCoCo watches which lines run"| B["jacocoTestReport writes an XML file"]
    B --> C["./gradlew sonar sends code + XML"]
    C --> D["SonarQube server: dashboard and quality gate"]
```

**The order matters.** SonarQube does not run your tests. It reads the XML file that **JaCoCo** wrote during
the tests. If the dashboard says "0% coverage" although you have tests, that file was missing: JaCoCo writes
HTML by default, not XML, or the path in the settings is wrong.

```kotlin
plugins {
    jacoco
    id("org.sonarqube") version "7.6.0.18749"
}

sonar {
    properties {
        property("sonar.projectKey", "cafe")
        property("sonar.coverage.jacoco.xmlReportPaths", "build/reports/jacoco/test/jacocoTestReport.xml")
    }
}

tasks.jacocoTestReport { reports { xml.required = true } }
```

## 5.6 Coverage: a useful number that lies

Coverage says which lines were *executed*, not which were *checked*. This test gives 100% coverage of `find`:

```java
@Test
void covers_everything() {
    menu.find(1);        // no assertion at all
}
```

Use coverage to find what you **forgot** to test. Never use it as proof that what you tested is right. (You
saw the real proof in chapter 3: break the code and watch the test fail.)

## 5.7 The quality gate

A **quality gate** is a rule with one answer: pass or fail. For example, "no new critical problem, and at
least 80% coverage *on new code*".

Why only new code? Because an old system may have 20% coverage. A gate on the whole project would block
everybody for months, so they would switch it off within a week. A gate on new code asks for something
possible: leave it better than you found it.

## 5.8 The three letters you will be asked about

| | Looks at | When | Finds | This lab |
|---|---|---|---|---|
| **SCA** | Your libraries | During the build | Known vulnerabilities in other people's code | Dependency-Check |
| **SAST** | Your source code | During the build | Dangerous patterns in your code | SonarQube (partly) |
| **DAST** | The running application | After it is deployed to a test system | What an attacker can really do from outside | OWASP ZAP (stretch goal) |

None replaces the others. A café checks the milk delivery (SCA), trains its staff (SAST), and sometimes sends
a mystery customer (DAST).

## Say it in your own words

1. What is a transitive dependency? (5.1)
2. Is the planted vulnerability exploitable in this service? Do you fix it anyway? (5.3)
3. Tests pass, and SonarQube shows 0% coverage. What do you check? (5.5)
4. Why put the gate on new code only? (5.7)

Now finish **steps 4 to 6** of [EXERCISE.md](../EXERCISE.md). Then go back to [COURSE.md](../COURSE.md) for
the interview questions.
