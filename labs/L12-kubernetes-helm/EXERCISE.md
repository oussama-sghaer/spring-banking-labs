# L12 — Kubernetes, Helm and OpenShift: exercise

## Goal

Deploy a small Spring Boot service on a local Kubernetes cluster (kind) with a Helm chart you
complete: health probes that Kubernetes actually acts on, resources, a hardened security context,
configuration from a ConfigMap, a secret mounted as a file, an autoscaler and a disruption budget.
Then deploy the same image to the OpenShift Developer Sandbox and write down what OpenShift does
differently.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Tools (install once, exact versions checked 2026-12-17):
  `winget install Kubernetes.kind --version 0.33.0` and `winget install Helm.Helm --version 4.3.3`
  (if winget does not list that exact version yet, take the newest and note it in README.md).
  `kubectl` comes with Docker Desktop (v1.36 is fine against the cluster's 1.37: one minor version of
  skew is supported). `curl` comes with Git Bash. Run the checks from **Git Bash**.
- RAM: the kind cluster (1 control plane + 2 workers) uses about 1.5 GB, the two app pods 2 × 384 MB.
  Stop the LedgerFlow stack first if Docker Desktop has less than 6 GB.
- Read `COURSE.md`. The workload in `src/` (an app called account-info) and the `Dockerfile` are
  **provided**: this week you write the deployment, not the app. Read `AccountInfoApplication.java`
  to see what it exposes.
- Create the cluster and build the jar:

  ```bash
  kind create cluster --config labs/L12-kubernetes-helm/kind/kind-config.yaml   # about 2 minutes
  ./gradlew :L12-kubernetes-helm:bootJar
  bash labs/L12-kubernetes-helm/checks/run-checks.sh                            # about 7 minutes when red
  ```

  On the skeleton chart, 12 of 16 checks fail. The script builds the image, loads it into kind
  (`kind load docker-image`), installs the chart and inspects what is running.
- When you stop for the day: `kind delete cluster --name l12`.

## The contract

| Item | Value |
|---|---|
| Cluster / context | kind cluster `l12`, context `kind-l12` |
| Release / namespace | `account-info` in namespace `l12` (`helm upgrade --install account-info chart -n l12 --create-namespace`) |
| Object names | Deployment, Service, ConfigMap, Secret, HPA and PDB all named `account-info` (the provided `account-info.fullname` helper) |
| Image | `l12-account-info:1.0.0`, `pullPolicy: IfNotPresent` |
| App port / Service port | container `8080` (port name `http`) / Service `80` |
| Values the checks set | `config.greeting` (via `--set`), `replicaCount` and `config.greeting` with bad values (schema test) |
| ConfigMap → app | environment variable `GREETING` |
| Secret → app | file `/etc/account-info/secret/api-key` (the app reports `secretMounted`, never the value) |
| Probes | readiness `/actuator/health/readiness`, liveness `/actuator/health/liveness`, plus a startup probe |
| HPA | `autoscaling/v2`, target the Deployment, min 2, max 5, CPU average utilization 70 % |
| PDB | `minAvailable: 1` (or `maxUnavailable: 1`) |

The checks (`checks/run-checks.sh`), in order: `helm lint --strict`; `values.schema.json` rejects
`replicaCount=two` and an empty `config.greeting`; install + rollout; 2 ready replicas; the three
probes; cpu/memory requests and a memory limit; security context (`runAsNonRoot`,
`allowPrivilegeEscalation: false`, `readOnlyRootFilesystem: true`, drop `ALL`); the greeting and the
secret file seen by the app; a Secret object; a ConfigMap change restarts the pods; HPA; PDB; then
**probes in action**: the script tells one pod to refuse traffic (`POST /admin/readiness/refuse`)
and expects it to leave the Service endpoints without a restart, then breaks its liveness
(`POST /admin/liveness/break`) and expects a container restart and a healed Deployment.

## Steps

1. Read the skeleton: `chart/Chart.yaml`, `values.yaml`, `templates/`. Run `helm template account-info
   labs/L12-kubernetes-helm/chart` and read the YAML it prints.
2. **Probes and resources** (`deployment.yaml`, `values.yaml`): a `startupProbe` (generous: the JVM
   needs a few seconds), a `readinessProbe` and a `livenessProbe` on the actuator groups. Requests for
   cpu and memory, a memory limit. Decide whether to set a CPU limit and write why in README.md
   (COURSE.md 3.4).
3. **ConfigMap** (`configmap.yaml`): `GREETING` from `.Values.config.greeting`, injected with `envFrom`
   or `env.valueFrom`. Add the annotation `checksum/config: {{ include (print $.Template.BasePath "/configmap.yaml") . | sha256sum }}`
   to the pod template so a changed ConfigMap rolls the pods.
4. **Secret** (`secret.yaml`): type `Opaque`, `stringData.api-key` from `.Values.secret.apiKey`,
   mounted read-only at `/etc/account-info/secret`. Not as an environment variable (COURSE.md 3.5).
5. **Security context**: pod `runAsNonRoot: true` + `seccompProfile: RuntimeDefault`; container
   `allowPrivilegeEscalation: false`, `readOnlyRootFilesystem: true`, `capabilities.drop: [ALL]`.
   The read-only root file system breaks the JVM's temp files: mount an `emptyDir` at `/tmp`.
6. **HPA and PDB** (`hpa.yaml`, `pdb.yaml`) with the numbers in the contract, values in `values.yaml`.
7. **Schema**: `chart/values.schema.json` (JSON Schema draft 7) so `helm lint` refuses a non-integer
   `replicaCount` and an empty `config.greeting`.
8. Run the checks until 16/16 pass. Then try by hand: `kubectl -n l12 get pods -w` in one terminal while
   you `helm upgrade --set config.greeting=...` in another; `kubectl -n l12 describe pod` after the
   liveness test (look at Events); `helm history account-info -n l12` and `helm rollback account-info 1 -n l12`.
9. **OpenShift Developer Sandbox** (needs your Red Hat account: free, 30 days, renewable; no card).
   Push the image to a registry you own (e.g. `ghcr.io/<you>/l12-account-info:1.0.0`, public or with a
   pull secret), then `oc login` with the token from the console, and
   `helm upgrade --install account-info chart --set image.repository=ghcr.io/<you>/l12-account-info`.
   Expose it with a Route (`oc expose svc/account-info` or a `route.yaml` template behind
   `{{- if .Capabilities.APIVersions.Has "route.openshift.io/v1" }}`). Screenshot the running pods and
   the Route URL answering `/api/v1/info` for README.md. Note the UID the pod runs as (`oc rsh`, `id`).

## Done when

- [ ] `bash labs/L12-kubernetes-helm/checks/run-checks.sh` ends with `16 passed, 0 failed`.
- [ ] `README.md` explains in your words: readiness vs liveness vs startup (and what goes wrong if
      liveness checks a database), requests vs limits and what Kubernetes does when the memory
      limit is hit, why the secret is a file and not an environment variable, what the checksum
      annotation does, and three differences you saw on OpenShift (random UID, Routes, SCC).
- [ ] OpenShift screenshot or the reason it could not be done (no account yet).
- [ ] `kind delete cluster --name l12` when done.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Time to ready | Pod `startedAt` to `Ready` condition (`kubectl get pod -o yaml`), with and without a CPU limit of `500m` |
| Rollout duration | `time helm upgrade --set config.greeting=...` for 2 replicas |
| Restart detection time | From `POST /admin/liveness/break` to the restart (`kubectl get events --sort-by=.lastTimestamp`); compare with `periodSeconds × failureThreshold` |
| Memory | `kubectl top pod` (needs metrics-server, stretch) or `maxHeapMb` from `/api/v1/info` vs the memory limit |

## Stretch goals

- Install metrics-server (`--kubelet-insecure-tls` on kind) and watch the HPA scale out under
  `hey -z 60s http://localhost:18080/api/v1/burn?ms=200` through a port-forward.
- An Ingress (ingress-nginx on kind with `extraPortMappings`) instead of port-forward.
- A `NetworkPolicy` that only lets the namespace's own pods reach the app (needs a CNI that enforces it, e.g. Calico on kind).
- `helm test`: a `templates/tests/` pod that curls the Service.
- Package and sign the chart (`helm package`, push to an OCI registry, `helm install oci://...`).

## How to verify

The checks start red. Expected first output on the skeleton:

```text
PASS  helm lint --strict
FAIL  values.schema.json rejects bad values
PASS  helm upgrade --install + rollout status
PASS  at least 2 ready replicas (2)
FAIL  probes
      -> readiness= liveness= startup=
...
FAIL  readiness probe in action
FAIL  liveness probe in action
PASS  the Deployment heals back to all replicas ready
== 4 passed, 12 failed
```
