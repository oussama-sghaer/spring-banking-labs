# L15 — Performance: load testing with k6, JFR and virtual threads: exercise

## Goal

Take a statement API that waits 100 ms on a legacy core system behind a 20-thread Tomcat pool, prove with an
open-model k6 test that it cannot meet "p95 under 500 ms at 300 requests per second", then make it meet the
SLO **without adding threads or rewriting it**: virtual threads, and the pinning fix that JFR points you to.
Record the before/after numbers; they go on your CV.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Docker Desktop running (k6 runs in `grafana/k6:2.4.0`, checked 2026-12-17). Pull it once:
  `docker pull grafana/k6:2.4.0`.
- Optional: JDK Mission Control to open `.jfr` files (the `jfr` command-line tool ships with the JDK).
- Run the checks (from the repository root):

  ```bash
  ./gradlew :L15-performance:test        # 6 checks, about 3 minutes; all 6 fail on the provided code
  ```

  The test JVM gives virtual threads **4 carrier threads** (`build.gradle.kts`), whatever your CPU, so the
  results do not depend on the PC.

## The contract

| Item | Expected |
|---|---|
| `GET /api/v1/runtime` | `"virtual":true` (requests run on virtual threads) |
| 200 concurrent `GET /api/v1/accounts/{id}/statement` with a 500 ms core call | all 200 OK in under 3 s (20 platform threads need 5 s; pinned virtual threads on 4 carriers 25 s) |
| JFR `jdk.VirtualThreadPinned` (threshold 10 ms) during 40 concurrent statements | no event (the recording is kept in `build/perf/pinning-check.jfr`) |
| `k6/statement.js` (`k6 inspect`) | one scenario, executor `constant-arrival-rate`, at least 300 iterations/s for at least 20 s; thresholds on `http_req_duration` with `p(95)<N`, N ≤ 500, on `http_req_failed` and on `checks` |
| k6 run against the app (after a warm-up) | exit code 0 (all thresholds met), summary in `build/perf/summary.json`, at least one request sent |
| summary | `http_req_duration` p(95) present, at least 5,000 iterations, 0 % failed requests |

`server.tomcat.threads.max: 20` stays as it is: the point is to do more with the same pool.

## Steps

1. **Baseline.** Run the app (`./gradlew :L15-performance:bootRun`, port 8095) and call
   `curl localhost:8095/api/v1/runtime`: a platform thread named `http-nio-...`.
2. **The k6 script.** Complete `k6/statement.js` (open model, thresholds, a check on status and `count`). Run it
   against the provided app:
   `docker run --rm -i -e BASE_URL=http://host.docker.internal:8095 grafana/k6:2.4.0 run - < labs/L15-performance/k6/statement.js`
   It must **fail** its p95 threshold: note p95, the achieved rate and `dropped_iterations` (your "before").
   (Git Bash: prefix the command with `MSYS_NO_PATHCONV=1`.)
3. **Virtual threads.** Set `spring.threads.virtual.enabled: true`. Rerun the checks: check 1 passes, check 2
   now takes **longer** than before. Why? (COURSE 3.3.)
4. **Find the pinning with JFR.** Open `build/perf/pinning-check.jfr` in JMC or run
   `jfr print --events jdk.VirtualThreadPinned labs/L15-performance/build/perf/pinning-check.jfr`. Follow the
   stack to the `synchronized` frame and replace it with a `ReentrantLock` (keep the per-connection guard).
   Checks 1-3 pass.
5. **Find the hotspot with JFR (measured, not checked).** Start the app with
   `-XX:StartFlightRecording=settings=profile,filename=build/perf/report.jfr`, drive
   `GET /api/v1/accounts/ACC-000001/report` with k6 for 30 s, and find in JMC (Method Profiling, Memory) the two
   reasons the report endpoint is slow. Fix them, measure again.
6. Run all six checks until they pass; rerun k6 by hand for your "after" numbers.

## Done when

- [ ] `./gradlew :L15-performance:test` ends with 6 passed.
- [ ] `README.md` has the before/after table and explains in your words: open vs closed model, Little's law for
      this service, why virtual threads first made it slower, and what JFR showed (event and stack).
- [ ] The report endpoint's two problems named, fixed, and measured.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | Before (platform threads) | Virtual threads, pinned | Virtual threads, fixed |
|---|---|---|---|
| k6 p95 / p99 at 300/s | | | |
| Achieved rate, dropped iterations | | | |
| Wall time, 200 concurrent requests (check 2) | | | |
| JFR pinned events | | | |
| Report endpoint p95 and allocation rate (JMC) | | n/a | |

Write down the machine (CPU, RAM, Docker Desktop) next to the numbers: they are only comparable on the same setup.

## Stretch goals

- Run the same test with `ramping-arrival-rate` up to the breaking point and plot p95 against the rate.
- Compare G1 and ZGC (`-XX:+UseZGC`) on the report endpoint: pause times from JFR `jdk.GarbageCollection`.
- Gatling instead of k6 for the same scenario (`gatling-maven-plugin` or the Gradle plugin), and compare reports.
- Run on JDK 25 (if installed) with the original `synchronized` code: JEP 491 removes this pinning case.
- Put the k6 run in CI with a smaller rate and keep `summary.json` as a build artifact.

## How to verify

The checks start red. Expected first output on the provided code (summarised):

```text
1. requests run on virtual threads                                   FAILED  "virtual":false
2. 200 concurrent statement requests ... under 3 s                   FAILED  ~5,100 ms
3. no virtual thread is pinned under load                            FAILED  virtual threads are off
4. the k6 script is an open model ...                                FAILED  no scenario
5. the k6 run against the app meets its thresholds                   FAILED  no request sent
6. the summary records p95, throughput and no failed requests         FAILED  no p(95)
```
