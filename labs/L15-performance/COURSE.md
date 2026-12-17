# L15 — Performance: load testing with k6, JFR and virtual threads: course

> Read this before EXERCISE.md. Time: about 4 hours of reading and trying the examples.
> Tools: Java 21, Spring Boot 4.2 (Tomcat 11), k6 2.4.0 (in Docker: `grafana/k6:2.4.0`), JDK Flight Recorder and
> JDK Mission Control (JMC, free download from adoptium.net or jdk.java.net/jmc).

## 1. Why it exists

"The statement page is slow at month end." Performance work starts with a **number** you can reproduce, not
with a guess: a load test that drives the realistic traffic, a service level objective (SLO) such as
"p95 under 300 ms at 300 requests per second", and a profile that shows where the time goes. Banks ask for it
because their peaks are predictable (salary day, month end, card sales) and because many Java services still
wait on slow legacy systems: the core banking host, a mainframe gateway, a partner API. Java 21's **virtual
threads** change how much waiting a service can absorb with the same memory; JFR tells you whether they work.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Latency percentiles (p50, p95, p99) | The time under which 50 / 95 / 99 % of requests finish; the tail is what users feel |
| Throughput | Completed requests per second |
| Open vs closed model | Open: requests arrive at a fixed rate whatever the system does (real users); closed: N virtual users wait for each answer before the next (hides slowdowns) |
| Coordinated omission | A closed-model tool that slows down with the server and so under-reports latency |
| SLO / threshold | The target (p95 < 300 ms) / k6's automated pass-fail on it |
| Little's law | Concurrency = throughput × latency (300/s × 0.1 s = 30 requests in flight) |
| Platform thread | One OS thread per Java thread (about 1 MB stack reserved, expensive to block) |
| Virtual thread | A cheap thread scheduled by the JVM on a few **carrier** threads; unmounts while it waits |
| Pinning | A virtual thread that cannot unmount (Java 21: blocking inside `synchronized` or a native frame) and holds its carrier |
| JFR | JDK Flight Recorder: low-overhead event recording built into the JVM (CPU samples, allocations, locks, GC, I/O, pinning) |
| Allocation rate / GC pause | Bytes allocated per second / time the application stops for garbage collection |

## 3. How it works

```mermaid
flowchart LR
    K6[k6 in Docker<br/>constant-arrival-rate 300/s] -->|HTTP| T[Tomcat 11<br/>max 20 platform threads]
    T --> C[StatementController] --> L[LegacyCoreClient<br/>100 ms wait in synchronized]
    T -.virtual threads on.-> V[one virtual thread per request<br/>on N carrier threads]
    JFR[(JFR recording)] -. events .- T & V & L
```

### 3.1 Load testing that tells the truth

Use an **open model**: k6's `constant-arrival-rate` executor starts a new iteration at a fixed rate and adds
virtual users when answers are slow, so a slow server shows up as high latency and `dropped_iterations` instead
of quietly lowering the rate. Put the SLO in **thresholds**: the run fails (exit code 99) when it is crossed, so
CI can gate on it. Warm up first (JIT compilation, connection pools) and run long enough that one GC or one
slow connect does not decide the p95. Report the environment with the numbers: a laptop with Docker Desktop
adds its own network latency.

### 3.2 Why 20 threads cap this service at 200 requests per second

Little's law: with 20 threads and 100 ms per request, at most 20 / 0.1 s = 200 requests per second. At 300/s
the queue grows by 100 requests every second and the latency of the last ones grows without limit. Options:
more threads (memory, context switches, and the pool is often fixed by the platform), asynchronous code
(WebFlux: a rewrite), or **virtual threads**: `spring.threads.virtual.enabled=true` makes Tomcat run each request
on a new virtual thread; while it sleeps in I/O it unmounts and the carrier runs another request.

### 3.3 Pinning and how JFR finds it

In Java 21, a virtual thread that blocks **inside a `synchronized` block or method** cannot unmount: it pins its
carrier (JDK 24 removed this case, JEP 491; banks often stay on 21 for years). Many old drivers and SDKs
synchronise on their connection objects, so turning virtual threads on can make a service *slower*: the
carriers (one per CPU core by default) become the new, smaller pool. JFR records each long pinned wait as a
`jdk.VirtualThreadPinned` event with the stack trace that shows the `synchronized` frame; the fix is a
`java.util.concurrent.locks.ReentrantLock`, a newer driver, or a newer JDK.

### 3.4 JFR in practice

Start a recording at launch or on a running JVM:

```bash
java -XX:StartFlightRecording=settings=profile,duration=60s,filename=build/perf/app.jfr -jar app.jar
jcmd <pid> JFR.start settings=profile name=load      # on a running JVM, then:
jcmd <pid> JFR.dump name=load filename=build/perf/load.jfr
jfr summary build/perf/load.jfr                       # which events, how many
jfr print --events jdk.VirtualThreadPinned build/perf/load.jfr
```

Open the file in JMC: "Method Profiling" (hot methods from CPU samples), "Memory" (allocation by class and
stack), "Lock Instances", "Garbage Collections". `profile` settings cost a few percent and are acceptable in
production for short recordings; `default` is cheaper and can run continuously.

## 4. Annotated examples

### 4.1 An open-model k6 script with SLO thresholds

```javascript
export const options = {
  scenarios: {
    statements: {
      executor: 'constant-arrival-rate',
      rate: 300, timeUnit: '1s', duration: '30s',   // 300 iterations per second, whatever the latency
      preAllocatedVUs: 50, maxVUs: 300,             // Little's law: 300/s × 0.1 s = 30 in flight, plus headroom
    },
  },
  thresholds: {
    http_req_duration: ['p(95)<300', 'p(99)<800'],
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
  },
};
```

### 4.2 Turning virtual threads on, and the pinning fix

```yaml
spring.threads.virtual.enabled: true   # Tomcat, @Async, scheduling and more run on virtual threads
```

```java
private final ReentrantLock lock = new ReentrantLock();

List<StatementLine> query(String accountId) {
    lock.lock();                        // a virtual thread waiting here, or sleeping inside, can unmount
    try {
        return callCoreSystem(accountId);
    } finally {
        lock.unlock();
    }
}
```

### 4.3 Reading JFR from code (what the checks do)

```java
try (Recording recording = new Recording()) {
    recording.enable("jdk.VirtualThreadPinned").withThreshold(Duration.ofMillis(10)).withStackTrace();
    recording.start();
    // ... drive load ...
    recording.stop();
    recording.dump(Path.of("build/perf/pinning-check.jfr"));
}
List<RecordedEvent> pinned = RecordingFile.readAllEvents(Path.of("build/perf/pinning-check.jfr"));
```

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| Closed-model test (fixed VUs, no arrival rate) | Coordinated omission: latency looks fine while the server is drowning | `constant-arrival-rate` / `ramping-arrival-rate` |
| Reporting the average | The slow tail is invisible | p95/p99 + thresholds |
| No warm-up, 10-second runs | JIT and connection set-up decide the result | Warm up, run 30 s or more, repeat |
| Virtual threads + `synchronized` around I/O (Java 21) | Pinning: throughput collapses to the number of cores | JFR pinning events, `ReentrantLock`, update drivers |
| Pooling virtual threads or using them for CPU work | No gain, extra overhead | One virtual thread per task, for waiting work |
| `ThreadLocal` caches with millions of virtual threads | Memory blow-up | Scoped values or no per-thread caches |
| Raising Tomcat threads to 1000 | Memory, context switches, the database pool becomes the queue | Fix the waiting model; size downstream pools explicitly |
| Profiling with `System.currentTimeMillis()` prints | Wrong place, wrong numbers | JFR + JMC |
| String concatenation and `Pattern.compile` in loops | High allocation rate, GC pressure | `StringBuilder`, precompiled `Pattern` (find it with JFR, see EXERCISE step 5) |

## 6. Interview questions

1. **p95 vs average: why do SLOs use percentiles?** The average hides the slow tail that real users hit; one slow downstream call per 20 requests shows in p95, not in the mean.
2. **Open vs closed load model?** Open sends at a fixed rate like real traffic; closed waits for answers and slows down with the server (coordinated omission).
3. **Little's law with an example.** In-flight = rate × latency: 300/s × 100 ms = 30; with 20 threads, 200/s is the ceiling.
4. **What problem do virtual threads solve, and what not?** Many concurrent blocking waits with cheap threads; they do not make CPU work faster or a slow database faster.
5. **What is pinning and how do you detect it?** A virtual thread that cannot unmount (Java 21: blocking in `synchronized`), found with JFR `jdk.VirtualThreadPinned` (or `-Djdk.tracePinnedThreads` on older 21 builds).
6. **Virtual threads vs WebFlux?** Same scalability for I/O-bound work with plain blocking code and normal stack traces; reactive still fits streaming and back-pressure.
7. **How do you find a memory or allocation problem?** JFR allocation samples and GC events in JMC, then the stack that allocates most.
8. **What would you put in a performance test in CI?** A short open-model run with thresholds on p95 and error rate against a stable environment, plus trend comparison; long soak tests outside the PR loop.
9. **Why did your service get slower after enabling virtual threads?** Pinning (synchronized I/O in a driver), or a downstream pool (JDBC) that became the bottleneck.
10. **Which GC would you choose for a payment API and why?** G1 by default (balanced); ZGC when p99 pause time matters with large heaps; measure with JFR GC events.

## 7. Further reading (in this order)

1. Oracle, "Virtual Threads" (Java 21 core libraries guide): https://docs.oracle.com/en/java/javase/21/core/virtual-threads.html
2. JEP 444 (virtual threads) and JEP 491 (synchronize without pinning, JDK 24): https://openjdk.org/jeps/444 and https://openjdk.org/jeps/491
3. Spring Boot reference, "Virtual threads": https://docs.spring.io/spring-boot/reference/features/task-execution-and-scheduling.html
4. k6 documentation: open and closed models, executors, thresholds: https://grafana.com/docs/k6/latest/using-k6/scenarios/concepts/open-vs-closed/ and https://grafana.com/docs/k6/latest/using-k6/thresholds/
5. JDK Flight Recorder and `jfr` tool: https://docs.oracle.com/en/java/javase/21/jfapi/ and JMC: https://github.com/openjdk/jmc
6. Gil Tene, "How NOT to Measure Latency" (talk, coordinated omission), searchable on YouTube/InfoQ.
