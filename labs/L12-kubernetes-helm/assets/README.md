# L12 assets

This lab needs no data files: its input is the **provided workload** and its packaging.

| Path | What |
|---|---|
| `src/main/java/.../AccountInfoApplication.java` | The app you deploy (provided): `GET /api/v1/info` reports the pod name, the `GREETING` it received, whether `/etc/account-info/secret/api-key` is mounted and whether a value starting with `lab12-` sits in its environment (it should not); `POST /admin/readiness/refuse`, `/admin/readiness/accept`, `/admin/liveness/break` flip Spring Boot's availability states so the checks can see Kubernetes react; `GET /api/v1/burn?ms=` burns CPU for the HPA stretch |
| `Dockerfile`, `.dockerignore` | Image `l12-account-info:1.0.0` from `build/libs/account-info.jar` (non-root UID 10001, group-0 permissions for OpenShift) |
| `kind/kind-config.yaml` | The kind cluster `l12` (1 control plane, 2 workers, node image pinned by digest) |
| `chart/` | The Helm chart skeleton you complete (TODOs) |
| `checks/run-checks.sh` | The 16 acceptance checks |

The secret value in `chart/values.yaml` (`lab12-dummy-api-key-not-a-secret`) is a labelled local dummy.

Expected results once the chart is complete: 2 ready pods, `/api/v1/info` answers
`"greeting":"Hello from the ConfigMap","secretMounted":true,"secretInEnvironment":false`, a refused
readiness removes exactly one pod IP from the EndpointSlice with `restartCount` unchanged, and a broken
liveness restarts that container within about 30 s (3 × 10 s with the course's numbers).
