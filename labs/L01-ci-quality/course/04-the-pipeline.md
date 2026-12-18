# Chapter 4: The pipeline

> 35 minutes. From "it works on my machine" to "it works, and here is the proof".

Friday, 17:40. A colleague merges "a tiny fix". It compiles on their laptop, because their laptop has a file
they forgot to commit. On Monday nobody can build the project, and three people spend the morning finding
out why.

A **pipeline** makes that Friday impossible. Every change is built and tested on a clean machine that has
nothing except what is in git. If a file was forgotten, the machine finds out in two minutes, not the team
on Monday.

## 4.1 Three words people mix up

| Term | What it means | Who presses the button for production? |
|---|---|---|
| Continuous **integration** (CI) | Every change is built and tested automatically | Not about production at all |
| Continuous **delivery** | Every change that passes is *ready* to deploy | A human |
| Continuous **deployment** | Every change that passes *is* deployed | Nobody |

Banks usually stop at delivery: the software could go live at any time, but a person approves it. This lab
is CI.

## 4.2 The vocabulary, from big to small

```mermaid
flowchart LR
    T["Trigger: somebody pushes"] --> W
    subgraph W["Pipeline (GitHub says 'workflow')"]
        subgraph J1["Job: build, on its own fresh machine"]
            S1["Step: get the code"] --> S2["Step: install Java"] --> S3["Step: ./gradlew build"]
        end
        subgraph J2["Job: scan, on another fresh machine"]
            S4["Step: get the code"] --> S5["Step: scan libraries"]
        end
    end
```

- **Trigger**: the event that starts everything, such as a push or a pull request.
- **Job**: a list of steps on **one** machine. Jobs run in parallel unless you say otherwise.
- **Step**: one command, or one ready-made action.
- **Runner** (Jenkins says **agent**): the machine that does the work.

**The surprise that catches everyone:** each job gets a *new, empty* machine. The second job does not see
the files of the first. That is why both jobs above begin with "get the code". To keep a file after a job
ends, you must upload it as an **artifact**.

| | Cache | Artifact |
|---|---|---|
| Contains | Things you could download again (libraries) | Things you produced (reports, the JAR) |
| Purpose | Speed | Keeping the results |
| If it disappears | The build is slower | You lost something |

## 4.3 Five minutes of YAML

All three tools are configured with text files, and two of them use YAML. It has few rules, but it is
strict about them:

```yaml
name: cafe            # key: value. The space after the colon is required
tables: 12            # a number
address:              # an object: the children are indented
  street: Main Road
  city: Tunis
drinks:               # a list: one dash per item
  - espresso
  - latte
staff:                # a list of objects. Look carefully at this shape
  - name: Mia
    role: barista     # same item as the line above: no new dash
  - name: Tom
    role: manager
```

- Indent with **spaces, never tabs**.
- Indentation **is** the structure. Two spaces too many means a different document.
- A new dash starts a new item. In a workflow, an extra dash cuts one step into two broken ones. This is
  the most common beginner error.
- `|` starts a text of several lines:

```yaml
run: |
  ./gradlew build
  echo "done"
```

## 4.4 A GitHub Actions workflow, built one piece at a time

Files in `.github/workflows/` are read by GitHub automatically. We write one for the café.

**Piece 1: when does it run?**

```yaml
name: cafe-ci
on:
  push:
    branches: [main]
  pull_request:
```

`push` protects the main branch. `pull_request` tells you *before* merging that something is broken, which
is when you want to know.

**Piece 2: what is it allowed to do?**

```yaml
permissions:
  contents: read
```

GitHub gives every run a temporary token for your repository. This workflow only reads code, so it gets read
access and nothing more. If one of the tools you use is ever hacked, the attacker holds a key that opens
almost nothing. The name for this is **least privilege**, and you will meet it again in every lab about
security.

**Piece 3: the job**

```yaml
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4            # a fresh machine is empty: get the code
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: 21
      - uses: gradle/actions/setup-gradle@v4 # keeps downloaded libraries between runs
      - run: ./gradlew build                 # compile + test
```

There are two kinds of steps. `uses:` runs an action somebody published. `run:` runs a command, exactly as in
your terminal. `with:` passes settings to an action.

**Piece 4: keep the evidence**

```yaml
      - if: always()
        uses: actions/upload-artifact@v4
        with:
          name: test-reports
          path: build/reports/tests
```

**Predict first:** what happens to the reports if you leave out `if: always()` and a test fails?

<details><summary>Answer</summary>

You lose them. When a step fails, GitHub skips the remaining steps. So the report is saved when everything is
fine (and nobody reads it), and thrown away when something broke (and you need it). `if: always()` means "run
this step even after a failure".
</details>

**What is `@v4`?** The version of the action. An action is *other people's code running with access to your
repository*. Teams with strict security write the full commit id instead of a version, because a tag can be
moved to different code later, and a commit id cannot.

## 4.5 Secrets

A scan in this lab can use an API key. Where do you put it?

```yaml
- run: ./gradlew scan -Pkey=8f2c-91ab          # NO. It is in git forever
```

Deleting the line later does not help: git remembers every version. A key that was pushed once is burned, and
you must replace it. Store the value in the repository settings (**Settings → Secrets and variables →
Actions**) and refer to it by name:

```yaml
- run: ./gradlew scan
  env:
    CAFE_API_KEY: ${{ secrets.CAFE_API_KEY }}
```

GitHub also replaces the value with `***` in the logs. Do not rely on that: never print a secret on purpose.

## 4.6 Gradle in two minutes

| Command | What it does |
|---|---|
| `./gradlew build` | Compile, test, and create the JAR |
| `./gradlew test` | Compile and test |
| `./gradlew assemble` | Compile and create the JAR, **without** tests |
| `./gradlew :L01-ci-quality:build` | The same as `build`, for this lab only |

`gradlew` is the **wrapper**: a small script that downloads the exact Gradle version written in
`gradle/wrapper/gradle-wrapper.properties`. Your laptop and the CI machine therefore use the same version.
Always use `./gradlew`, never a `gradle` you installed yourself.

## 4.7 The same idea in GitLab CI

You understand the concepts now, so this is only a translation. GitLab reads one file, `.gitlab-ci.yml`, at
the root of the repository:

```yaml
stages: [build, test]                  # the order. Jobs in the same stage run in parallel

default:
  image: eclipse-temurin:21-jdk        # every job runs inside this container: Java is already there
  cache:
    key: gradle
    paths: [.gradle/caches, .gradle/wrapper]

variables:
  GRADLE_USER_HOME: "$CI_PROJECT_DIR/.gradle"

compile:                               # you choose the job's name
  stage: build
  script: ./gradlew assemble

unit-tests:
  stage: test
  script: ./gradlew test
  artifacts:
    when: always                       # the cousin of if: always()
    reports:
      junit: "**/build/test-results/test/*.xml"
```

- **No checkout step.** GitLab gets the code for you.
- **No "install Java" step.** The container image has it.
- **Why `GRADLE_USER_HOME`?** GitLab can only cache files *inside* the project folder, and Gradle normally
  stores its libraries in your home folder. This line moves them. Without it the cache is silently empty,
  and every build is slow.
- **`reports: junit`** lets GitLab show the failed tests directly in the merge request.

## 4.8 The same idea in Jenkins

Jenkins is the oldest of the three, and many large banks still run on it. The file is a `Jenkinsfile`, and it
is not YAML but a small language based on Groovy:

```groovy
pipeline {
    agent { docker { image 'eclipse-temurin:21-jdk' } }     // which machine
    options { timeout(time: 20, unit: 'MINUTES') }          // a stuck build must not block others
    stages {
        stage('Build') { steps { sh './gradlew assemble' } }
        stage('Test')  { steps { sh './gradlew test' } }
    }
    post {
        always { junit '**/build/test-results/test/*.xml' } // runs after success and after failure
    }
}
```

Jenkins does not exist until somebody installs it and keeps it updated. That is freedom, and also work.

## 4.9 One dictionary for all three

| Idea | GitHub Actions | GitLab CI | Jenkins |
|---|---|---|---|
| File | `.github/workflows/*.yml` | `.gitlab-ci.yml` | `Jenkinsfile` |
| Group of commands | job with `steps:` | job with `script:` | `stage` with `steps` |
| Order | jobs are parallel, `needs:` adds order | `stages:` | stages run from top to bottom |
| Run a command | `run:` | `script:` | `sh '...'` |
| "Even if it failed" | `if: always()` | `when: always` | `post { always { } }` |
| Where you meet it | Open source, startups | Companies hosting their own GitLab | Large companies with a long history |

In an interview, "I know the concepts and I have written the same pipeline in all three" is a much stronger
answer than "I know GitHub Actions".

## Common mistakes

| Symptom | The usual reason |
|---|---|
| The workflow never appears in the Actions tab | Wrong folder, or the file is not pushed |
| "did not find expected key" | Indentation, or a tab |
| `./gradlew: Permission denied` | Windows did not save the "executable" flag: `git update-index --chmod=+x gradlew`, then commit |
| Works locally, fails in CI | A file is not committed, or an environment variable exists only on your laptop |
| No reports after a failure | `if: always()` is missing |

## Say it in your own words

1. Why does each job have to get the code again? (4.2)
2. What is the difference between a cache and an artifact? (4.2)
3. You pushed an API key by mistake and deleted it in the next commit. Are you safe? (4.5)
4. Why does GitLab need `GRADLE_USER_HOME` and GitHub does not mention it? (4.7)

You can now do **steps 1 to 3** of [EXERCISE.md](../EXERCISE.md). Doing them before chapter 5 is a good
idea: fresh knowledge evaporates quickly.

Next: [Chapter 5, scanning and quality](05-scanning-and-quality.md)
