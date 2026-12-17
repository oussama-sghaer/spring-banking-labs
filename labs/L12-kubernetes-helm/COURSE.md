# L12 — Kubernetes, Helm and OpenShift: course

> Read this before EXERCISE.md. Time: about 4 hours of reading and trying the commands.
> Tools: kind 0.33.0 (Kubernetes 1.37), Helm 4.3, kubectl, OpenShift Developer Sandbox (optional).

## 1. Why it exists

A bank runs hundreds of services, each in several copies, across data centres or cloud regions. Someone
has to start them, restart them when they hang, stop sending them traffic while they warm up, replace
them one by one during a release without downtime, give each one the right configuration and secrets,
and add copies when the month-end load arrives. Doing that with scripts on virtual machines is what
banks did until about 2018.

**Kubernetes** does it from a description: you declare "three copies of this image, with this much
memory, healthy when `/actuator/health/readiness` says UP", and controllers keep reality equal to that
description, forever. **Helm** packages those descriptions as a versioned, configurable **chart**,
so the same chart deploys to a laptop, a test cluster and production with different values.
**OpenShift** is Red Hat's Kubernetes distribution, common in banks because it comes with stricter
security defaults, an integrated registry and builds, and commercial support.

In LedgerFlow, milestone M09 deploys every service with Helm on kind; this lab teaches the parts on
one small service first.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Cluster, node | A set of machines (nodes) run by a control plane (API server, scheduler, controllers, etcd) |
| Pod | The smallest unit: one or more containers sharing a network namespace and volumes; gets one IP |
| Deployment / ReplicaSet | Keeps N identical pods running; a Deployment manages ReplicaSets to roll out new versions |
| Service | A stable virtual IP and DNS name in front of the **ready** pods that match its selector |
| EndpointSlice | The live list of pod IPs behind a Service, with a `ready` condition per pod |
| Namespace | A folder for objects: names, quotas and access rules apply per namespace |
| ConfigMap / Secret | Key-value configuration / the same for sensitive values (base64 in the API, **not encrypted** by default) |
| Probe | A check the kubelet runs on a container: startup, readiness, liveness |
| requests / limits | What the scheduler reserves for a container / the most it may use (CPU throttled, memory OOM-killed) |
| QoS class | Guaranteed (requests = limits), Burstable, BestEffort: who is evicted first under pressure |
| HPA | HorizontalPodAutoscaler: changes the replica count from metrics (CPU, memory, custom) |
| PDB | PodDisruptionBudget: how many pods may be down during voluntary disruptions (node drain, upgrade) |
| securityContext | Linux security settings for a pod/container: user, capabilities, read-only file system, seccomp |
| Chart / release / values | A Helm package / one installation of it / the parameters of that installation |
| kind | "Kubernetes in Docker": each node is a Docker container; for laptops and CI, not production |
| Route / SCC (OpenShift) | OpenShift's HTTP exposure object / Security Context Constraints, the admission rules for pod security |

## 3. How it works

```mermaid
sequenceDiagram
    participant You as helm upgrade --install
    participant API as API server
    participant D as Deployment controller
    participant S as Scheduler
    participant K as kubelet (node)
    participant E as EndpointSlice controller
    You->>API: Deployment, Service, ConfigMap, Secret, HPA, PDB (rendered from the chart)
    API->>D: new Deployment spec
    D->>API: ReplicaSet with 2 pods
    S->>API: pod A -> worker, pod B -> worker2 (fits the cpu/memory requests)
    K->>K: pull image, mount Secret + emptyDir, start container
    K->>K: startupProbe until OK, then readiness + liveness every period
    K->>API: pod Ready=true
    E->>API: add pod IP to the Service's EndpointSlice
    Note over K,E: readiness fails -> Ready=false -> IP removed, no restart
    Note over K: liveness fails failureThreshold times -> container restarted
```

### 3.1 Desired state and controllers

You never "start a pod" in production. You write the desired state; controllers compare it with the
actual state in a loop and act on the difference. Delete a pod by hand and the ReplicaSet creates a
new one; kill a node and its pods are rescheduled. A rolling update creates a new ReplicaSet and moves
pods over one at a time (`maxSurge`, `maxUnavailable`), waiting for each new pod to be **ready**.
That is why a correct readiness probe is what makes a release zero-downtime.

### 3.2 The three probes, and Spring Boot's health groups

| Probe | Question | On failure | Spring Boot endpoint |
|---|---|---|---|
| startup | Has the app finished starting? | Keeps waiting until `failureThreshold × periodSeconds`, then restarts | Use the liveness group with a generous threshold |
| readiness | Should it receive traffic now? | Removed from the Service endpoints, **not restarted** | `/actuator/health/readiness` (`ReadinessState`) |
| liveness | Is it hopelessly broken? | Container **restarted** | `/actuator/health/liveness` (`LivenessState`) |

Liveness and readiness run only after the startup probe has succeeded. Spring Boot publishes
`AvailabilityChangeEvent`s: readiness becomes `ACCEPTING_TRAFFIC` after start-up and `REFUSING_TRAFFIC`
during graceful shutdown. **Never put external dependencies (database, Kafka) in the liveness group**:
when the database goes down, every pod would be restarted in a loop, which makes the outage worse.
They may go in readiness when the pod truly cannot serve without them.

### 3.3 Configuration and the checksum trick

A ConfigMap can reach a pod as environment variables (`envFrom`, `env.valueFrom.configMapKeyRef`) or
as files. Environment variables are read once at container start: changing the ConfigMap does **not**
change running pods. Helm's classic answer is an annotation on the pod template with the checksum of
the rendered ConfigMap: a new value gives a new checksum, a changed pod template, and a rolling update.

### 3.4 Requests, limits and the JVM

- The **scheduler** places pods by **requests** only. A node is "full" when the requests add up, not
  when the real usage does.
- **Memory limit** exceeded → the container is OOM-killed (exit 137) and restarted. Size the JVM from
  the limit: `-XX:MaxRAMPercentage=75` (the provided Dockerfile) leaves 25 % for metaspace, threads,
  direct buffers and the code cache.
- **CPU limit** exceeded → the container is **throttled** (slowed down), not killed. Many teams set a
  CPU request but no CPU limit for JVM services: throttling during start-up or GC makes latency spiky
  and can fail probes. Others need limits for cost control or multi-tenant fairness. Measure both.
- The JVM reads the cgroup limits: `Runtime.availableProcessors()` follows the CPU limit (or the
  request with recent JDKs' container support), and the heap follows the memory limit.

### 3.5 Secrets

A Secret is base64-encoded, not encrypted. Protect it with RBAC (who may `get secrets`), encryption at
rest in etcd (a cluster setting), and preferably an external store (Vault, Azure Key Vault through the
CSI driver, External Secrets Operator). Mount secrets as **files**: environment variables leak into
crash dumps, `/proc/<pid>/environ`, child processes and "print the config" debug endpoints, and cannot
be rotated without a restart; a mounted Secret file is updated in place by the kubelet. Never put a
real secret in `values.yaml` or git: pass it at install time (`--set-file`, a sealed secret, or a
reference to the external store).

### 3.6 Security context: least privilege

| Setting | Why |
|---|---|
| `runAsNonRoot: true` + a numeric `USER` in the image | A container escape as root is a node compromise |
| `allowPrivilegeEscalation: false` | No setuid binaries gaining root |
| `capabilities.drop: [ALL]` | A Java service needs no Linux capabilities |
| `readOnlyRootFilesystem: true` + `emptyDir` at `/tmp` | An attacker cannot write tools into the image; the JVM still gets its temp dir |
| `seccompProfile: RuntimeDefault` | Blocks rare, dangerous system calls |

These settings are what the Kubernetes **Pod Security Standards** "restricted" profile demands, and
roughly what OpenShift's default SCC enforces.

### 3.7 Helm

A chart is templates (Go templates + Sprig functions) + `values.yaml` + `Chart.yaml` (+ optional
`values.schema.json`, dependencies, tests). `helm upgrade --install` renders the templates with the
values and sends the result to the API server, recording a **release revision** (a Secret in the
namespace), so `helm history` and `helm rollback` work. `--wait` waits until the Deployment's pods are
ready. `helm lint --strict` checks the chart and validates values against `values.schema.json`.
Helm 4 (November 2025) keeps the chart format (`apiVersion: v2`) and adds server-side apply by default
and WebAssembly plugins; most Helm 3 knowledge carries over.

### 3.8 OpenShift in one page

- **Random UIDs**: the restricted SCC runs your container with an arbitrary UID from a namespace range,
  always in group 0. Images must not assume a fixed user: give group 0 the same rights as the user
  (`chgrp -R 0 /app && chmod -R g=u /app`), as the provided Dockerfile does.
- **Routes** expose Services over HTTP(S) with the cluster's router (HAProxy); Ingress also works.
- **Projects** = namespaces with extra metadata; `oc` = `kubectl` + OpenShift commands (`oc new-app`,
  `oc start-build`, `oc rsh`).
- **Builds and ImageStreams** (S2I) can build images in the cluster; most teams build in CI instead.
- The **Developer Sandbox** is a free, time-limited shared cluster: small quotas (memory, pods), no
  cluster-admin, no cluster-scoped objects (so no CRDs or cluster-wide operators of your own).

## 4. Annotated examples

### 4.1 Probes on the actuator groups

```yaml
startupProbe:                       # up to 40 x 3 s = 2 min to start before a restart
  httpGet: { path: /actuator/health/liveness, port: http }
  periodSeconds: 3
  failureThreshold: 40
readinessProbe:                     # out of the Service after 2 failures (~10 s)
  httpGet: { path: /actuator/health/readiness, port: http }
  periodSeconds: 5
  failureThreshold: 2
livenessProbe:                      # restarted after 3 failures (~30 s)
  httpGet: { path: /actuator/health/liveness, port: http }
  periodSeconds: 10
  failureThreshold: 3
```

### 4.2 Checksum annotation and values in templates

```yaml
spec:
  template:
    metadata:
      annotations:
        checksum/config: {{ include (print $.Template.BasePath "/configmap.yaml") . | sha256sum }}
    spec:
      containers:
        - name: account-info
          envFrom:
            - configMapRef: { name: {{ include "account-info.fullname" . }} }
          resources:
            {{- toYaml .Values.resources | nindent 12 }}      # nindent: newline + indentation, the usual source of YAML bugs
```

### 4.3 Secret as a read-only file, writable /tmp

```yaml
          volumeMounts:
            - { name: secret, mountPath: /etc/account-info/secret, readOnly: true }
            - { name: tmp, mountPath: /tmp }
      volumes:
        - name: secret
          secret: { secretName: {{ include "account-info.fullname" . }} }   # key api-key -> file api-key
        - name: tmp
          emptyDir: {}
```

### 4.4 A values schema

```json
{
  "$schema": "https://json-schema.org/draft-07/schema#",
  "type": "object",
  "required": ["replicaCount", "config"],
  "properties": {
    "replicaCount": { "type": "integer", "minimum": 1 },
    "config": { "type": "object", "required": ["greeting"],
                "properties": { "greeting": { "type": "string", "minLength": 1 } } }
  }
}
```

### 4.5 Looking around

```bash
kubectl -n l12 get deploy,rs,pods,svc,endpointslices,hpa,pdb -o wide
kubectl -n l12 describe pod <pod>                         # Events: probe failures, OOMKilled, scheduling
kubectl -n l12 logs <pod> --previous                       # logs of the container before its last restart
kubectl -n l12 get events --sort-by=.lastTimestamp
helm get manifest account-info -n l12                       # exactly what Helm sent
helm template account-info labs/L12-kubernetes-helm/chart --debug   # render without a cluster
```

## 5. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| Liveness probe checks the database | A database outage restarts every pod in a loop | Liveness = the JVM itself; dependencies at most in readiness |
| No startup probe, short liveness delay | Slow JVM start → killed before it is up → CrashLoopBackOff | `startupProbe` with a generous budget |
| Memory limit without JVM sizing | Heap + metaspace exceed the limit → OOMKilled under load | `-XX:MaxRAMPercentage=75`, measure real usage |
| Tight CPU limit on a JVM | Throttling during start-up and GC, latency spikes, failed probes | CPU request, no or a generous CPU limit; measure |
| Changing a ConfigMap and expecting pods to see it | Env vars keep the old value until a restart | Checksum annotation, or mount as files and reload |
| Real secrets in `values.yaml` | In git history forever | External secret store, `--set-file` at deploy time, sealed secrets |
| Image runs as root / writes into its own file system | Rejected by restricted policies and OpenShift; bigger blast radius | Numeric non-root `USER`, group-0 permissions, read-only root fs + `emptyDir` |
| `latest` image tag with `IfNotPresent` | Nodes run different code under the same tag | Immutable tags (version or digest) |
| One replica, no PDB | Node drain or upgrade = outage | ≥ 2 replicas, PDB, topology spread |
| YAML indentation in templates | Silent wrong structure or render errors | `nindent`/`toYaml`, `helm template`, `helm lint --strict`, a schema |

## 6. Interview questions

1. **Readiness vs liveness vs startup probe?** Readiness gates traffic (removed from endpoints, no restart); liveness restarts a stuck container; startup protects slow starts by delaying the other two.
2. **What happens during a rolling update?** A new ReplicaSet scales up and the old one down within `maxSurge`/`maxUnavailable`, each new pod must be ready before the next step; rollback = switch back to the previous ReplicaSet.
3. **Requests vs limits?** Requests reserve capacity for scheduling and define QoS; limits cap usage: CPU is throttled, memory over the limit is OOM-killed.
4. **How do you size a JVM in a container?** From the memory limit with `MaxRAMPercentage` (about 75 %), leave room for non-heap; set CPU requests realistically; measure with JFR/metrics.
5. **ConfigMap vs Secret, and how do you protect secrets?** Same mechanism, Secrets are base64 not encrypted; protect with RBAC, etcd encryption, an external vault, file mounts, no secrets in git.
6. **How does a Service find pods?** Label selector → EndpointSlices of ready pod IPs; kube-proxy (iptables/IPVS) or eBPF routes the ClusterIP to them.
7. **What does an HPA need to work?** A metrics source (metrics-server or a custom metrics adapter), resource requests (utilization is relative to them), min/max replicas; it reacts in tens of seconds, not instantly.
8. **What is a PodDisruptionBudget for?** Limits voluntary evictions (drains, upgrades) so a minimum number of replicas stays up; it does not protect against node crashes.
9. **Why Helm, and what are its limits?** Versioned, parameterised releases with history and rollback; but templates can become complex, and drift outside Helm is not reconciled (GitOps tools like Argo CD fix that).
10. **What changes on OpenShift?** Random UIDs under the restricted SCC (images must be group-0 friendly), Routes, Projects, integrated builds and registry, stricter defaults, `oc`.

## 7. Further reading (in this order)

1. Kubernetes concepts, "Workloads" and "Services": https://kubernetes.io/docs/concepts/
2. Configure liveness, readiness and startup probes: https://kubernetes.io/docs/tasks/configure-pod-container/configure-liveness-readiness-startup-probes/
3. Resource management for pods and containers: https://kubernetes.io/docs/concepts/configuration/manage-resources-containers/
4. Pod Security Standards: https://kubernetes.io/docs/concepts/security/pod-security-standards/
5. Spring Boot reference, "Kubernetes probes" and container images: https://docs.spring.io/spring-boot/reference/actuator/endpoints.html#actuator.endpoints.kubernetes-probes
6. Helm docs, chart template guide and best practices: https://helm.sh/docs/chart_template_guide/ and https://helm.sh/docs/chart_best_practices/
7. kind quick start: https://kind.sigs.k8s.io/docs/user/quick-start/
8. Red Hat Developer Sandbox: https://developers.redhat.com/developer-sandbox
9. OpenShift docs, "Managing security context constraints": https://docs.redhat.com/en/documentation/openshift_container_platform/
