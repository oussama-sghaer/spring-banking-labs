#!/usr/bin/env bash
# Lab 12 acceptance checks. Run from the repository root, with Docker Desktop running and the kind cluster created:
#   kind create cluster --config labs/L12-kubernetes-helm/kind/kind-config.yaml
#   ./gradlew :L12-kubernetes-helm:bootJar
#   bash labs/L12-kubernetes-helm/checks/run-checks.sh
# Needs on PATH: docker, kind, helm (v4), kubectl, curl. No jq: everything is read with kubectl jsonpath.
# Exit code = number of failed checks. Each check prints PASS or FAIL with the reason.
set -u
LAB="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CHART="$LAB/chart"
NS=l12
RELEASE=account-info
CLUSTER=l12
IMAGE=l12-account-info:1.0.0
CTX="kind-$CLUSTER"
K="kubectl --context $CTX -n $NS"
FAILED=0
PASSED=0
PF_PIDS=()

pass() { PASSED=$((PASSED + 1)); echo "PASS  $1"; }
fail() { FAILED=$((FAILED + 1)); echo "FAIL  $1"; echo "      -> $2"; }
cleanup() { for p in "${PF_PIDS[@]:-}"; do [ -n "$p" ] && kill "$p" 2>/dev/null; done; }
trap cleanup EXIT

# jsonpath of the live Deployment's first container
c() { $K get deploy "$RELEASE" -o jsonpath="{.spec.template.spec.containers[0]$1}" 2>/dev/null; }

port_forward() {   # port_forward <target> <localPort>: starts kubectl port-forward and waits until it answers
    $K port-forward "$1" "$2:${3:-8080}" >/dev/null 2>&1 &
    PF_PIDS+=($!)
    for _ in $(seq 1 60); do curl -s -o /dev/null "http://127.0.0.1:$2/actuator/health/liveness" && return 0; sleep 1; done
    return 1
}

stop_port_forwards() { cleanup; PF_PIDS=(); sleep 1; }

json_field() {     # json_field <json> <key>: value of a top-level string/bool/number field (flat JSON only)
    echo "$1" | tr -d '\n' | sed -n "s/.*\"$2\":\(\"[^\"]*\"\|[a-z0-9.]*\).*/\1/p" | tr -d '"'
}

echo "== Lab 12 checks (cluster $CLUSTER, namespace $NS, release $RELEASE)"
for tool in docker kind helm kubectl curl; do
    command -v "$tool" >/dev/null || { echo "missing tool: $tool (EXERCISE.md 'Before you start')"; exit 99; }
done
kind get clusters 2>/dev/null | grep -qx "$CLUSTER" || { echo "no kind cluster '$CLUSTER': kind create cluster --config labs/L12-kubernetes-helm/kind/kind-config.yaml"; exit 99; }
[ -f "$LAB/build/libs/account-info.jar" ] || { echo "missing build/libs/account-info.jar: ./gradlew :L12-kubernetes-helm:bootJar"; exit 99; }

# --- 1. Chart quality (no cluster needed) ---------------------------------------------------------------
if out=$(helm lint "$CHART" --strict 2>&1); then pass "helm lint --strict"; else fail "helm lint --strict" "$(echo "$out" | grep -E 'ERROR|WARNING' | head -3)"; fi

if helm lint "$CHART" --strict --set replicaCount=two >/dev/null 2>&1 \
   || helm lint "$CHART" --strict --set config.greeting= >/dev/null 2>&1; then
    fail "values.schema.json rejects bad values" "helm lint accepted replicaCount=two or an empty config.greeting: add chart/values.schema.json"
else
    pass "values.schema.json rejects bad values (replicaCount=two, empty config.greeting)"
fi

# --- 2. Install -----------------------------------------------------------------------------------------
docker build -q -t "$IMAGE" "$LAB" >/dev/null 2>&1 && kind load docker-image "$IMAGE" --name "$CLUSTER" >/dev/null 2>&1
if out=$(helm upgrade --install "$RELEASE" "$CHART" --kube-context "$CTX" -n "$NS" --create-namespace --wait --timeout 4m 2>&1) \
   && $K rollout status deploy/"$RELEASE" --timeout=120s >/dev/null 2>&1; then
    pass "helm upgrade --install + rollout status"
else
    fail "helm upgrade --install + rollout status" "$(echo "$out" | tail -3)"
    echo "== $PASSED passed, $FAILED failed (install failed: the remaining checks need a running release)"; exit "$FAILED"
fi

ready=$($K get deploy "$RELEASE" -o jsonpath='{.status.readyReplicas}')
[ "${ready:-0}" -ge 2 ] && pass "at least 2 ready replicas ($ready)" || fail "at least 2 ready replicas" "readyReplicas=${ready:-0}"

# --- 3. Pod spec ----------------------------------------------------------------------------------------
[ "$(c '.readinessProbe.httpGet.path')" = "/actuator/health/readiness" ] && [ "$(c '.livenessProbe.httpGet.path')" = "/actuator/health/liveness" ] \
    && [ -n "$(c '.startupProbe.httpGet.path')" ] \
    && pass "startup, readiness and liveness probes on the actuator health groups" \
    || fail "probes" "readiness=$(c '.readinessProbe.httpGet.path') liveness=$(c '.livenessProbe.httpGet.path') startup=$(c '.startupProbe.httpGet.path')"

res="$(c '.resources.requests.cpu')|$(c '.resources.requests.memory')|$(c '.resources.limits.memory')"
[[ "$res" != *"||"* && "$res" != "|"* && "$res" != *"|" ]] && pass "cpu/memory requests and a memory limit ($res)" || fail "resources" "requests.cpu|requests.memory|limits.memory = '$res'"

podsec=$($K get deploy "$RELEASE" -o jsonpath='{.spec.template.spec.securityContext.runAsNonRoot}')
sec="$podsec|$(c '.securityContext.allowPrivilegeEscalation')|$(c '.securityContext.readOnlyRootFilesystem')|$(c '.securityContext.capabilities.drop[0]')"
[ "$sec" = "true|false|true|ALL" ] && pass "securityContext: non-root, no privilege escalation, read-only root fs, drop ALL" \
    || fail "securityContext" "runAsNonRoot|allowPrivilegeEscalation|readOnlyRootFilesystem|drop = '$sec'"

# --- 4. ConfigMap and Secret, seen by the app ----------------------------------------------------------
port_forward "svc/$RELEASE" 18080 80 || fail "port-forward to the Service" "no answer on 127.0.0.1:18080"
info=$(curl -s http://127.0.0.1:18080/api/v1/info)
[ "$(json_field "$info" greeting)" = "Hello from the ConfigMap" ] && pass "GREETING comes from the ConfigMap" \
    || fail "GREETING comes from the ConfigMap" "app says greeting='$(json_field "$info" greeting)'"
[ "$(json_field "$info" secretMounted)" = "true" ] && [ "$(json_field "$info" secretInEnvironment)" = "false" ] \
    && pass "the Secret is a mounted file, not an environment variable" \
    || fail "Secret as a file" "secretMounted=$(json_field "$info" secretMounted) secretInEnvironment=$(json_field "$info" secretInEnvironment)"
[ "$($K get secret "$RELEASE" -o jsonpath='{.type}' 2>/dev/null)" = "Opaque" ] && pass "Secret object '$RELEASE' exists" \
    || fail "Secret object" "no Secret named $RELEASE in namespace $NS"
stop_port_forwards

new="Bonjour from helm upgrade $RANDOM"
helm upgrade "$RELEASE" "$CHART" --kube-context "$CTX" -n "$NS" --reuse-values --set "config.greeting=$new" --wait --timeout 3m >/dev/null 2>&1
$K rollout status deploy/"$RELEASE" --timeout=120s >/dev/null 2>&1
port_forward "svc/$RELEASE" 18080 80
seen=""
for _ in $(seq 1 20); do seen=$(json_field "$(curl -s http://127.0.0.1:18080/api/v1/info)" greeting); [ "$seen" = "$new" ] && break; sleep 2; done
[ "$seen" = "$new" ] && pass "a ConfigMap change rolls the pods (checksum annotation)" \
    || fail "ConfigMap change rolls the pods" "after helm upgrade --set config.greeting the app still says '$seen'"
stop_port_forwards
helm upgrade "$RELEASE" "$CHART" --kube-context "$CTX" -n "$NS" --reset-values --wait --timeout 3m >/dev/null 2>&1

# --- 5. HPA and PDB -------------------------------------------------------------------------------------
hpa=$($K get hpa "$RELEASE" -o jsonpath='{.apiVersion}|{.spec.scaleTargetRef.name}|{.spec.minReplicas}|{.spec.maxReplicas}|{.spec.metrics[0].resource.name}|{.spec.metrics[0].resource.target.averageUtilization}' 2>/dev/null)
[ "$hpa" = "autoscaling/v2|$RELEASE|2|5|cpu|70" ] && pass "HPA autoscaling/v2: 2..5 replicas at 70% CPU" \
    || fail "HPA" "apiVersion|target|min|max|metric|utilization = '$hpa' (expected autoscaling/v2|$RELEASE|2|5|cpu|70)"
pdb=$($K get pdb "$RELEASE" -o jsonpath='{.spec.minAvailable}{.spec.maxUnavailable}' 2>/dev/null)
[ "$pdb" = "1" ] && pass "PodDisruptionBudget keeps 1 pod during voluntary disruptions" || fail "PodDisruptionBudget" "minAvailable/maxUnavailable = '$pdb' (expected minAvailable 1 or maxUnavailable 1)"

# --- 6. Probes in action ---------------------------------------------------------------------------------
pod=$($K get pods -l app.kubernetes.io/instance="$RELEASE" -o jsonpath='{.items[0].metadata.name}')
ip=$($K get pod "$pod" -o jsonpath='{.status.podIP}')
restarts=$($K get pod "$pod" -o jsonpath='{.status.containerStatuses[0].restartCount}')
port_forward "pod/$pod" 18081 8080
curl -s -X POST http://127.0.0.1:18081/admin/readiness/refuse >/dev/null
gone=no
for _ in $(seq 1 30); do
    readyIps=$($K get endpointslices -l kubernetes.io/service-name="$RELEASE" -o jsonpath='{range .items[*].endpoints[?(@.conditions.ready==true)]}{.addresses[0]}{" "}{end}')
    [[ " $readyIps " != *" $ip "* ]] && [ "$($K get pod "$pod" -o jsonpath='{.status.containerStatuses[0].ready}')" = "false" ] && { gone=yes; break; }
    sleep 2
done
now=$($K get pod "$pod" -o jsonpath='{.status.containerStatuses[0].restartCount}')
[ "$gone" = yes ] && [ "$now" = "$restarts" ] && pass "readiness DOWN: pod leaves the Service endpoints and is not restarted" \
    || fail "readiness probe in action" "still a ready endpoint or restarted (ready endpoints: '$readyIps', restarts $restarts -> $now)"
curl -s -X POST http://127.0.0.1:18081/admin/readiness/accept >/dev/null
curl -s -X POST http://127.0.0.1:18081/admin/liveness/break >/dev/null
stop_port_forwards
restarted=no
for _ in $(seq 1 45); do
    [ "$($K get pod "$pod" -o jsonpath='{.status.containerStatuses[0].restartCount}' 2>/dev/null)" -gt "$restarts" ] 2>/dev/null && { restarted=yes; break; }
    sleep 2
done
[ "$restarted" = yes ] && pass "liveness DOWN: the container is restarted" || fail "liveness probe in action" "restartCount of $pod still $restarts after 90 s"
$K rollout status deploy/"$RELEASE" --timeout=120s >/dev/null 2>&1 && [ "$($K get deploy "$RELEASE" -o jsonpath='{.status.readyReplicas}')" -ge 2 ] \
    && pass "the Deployment heals back to all replicas ready" || fail "self-healing" "readyReplicas=$($K get deploy "$RELEASE" -o jsonpath='{.status.readyReplicas}')"

echo "== $PASSED passed, $FAILED failed"
exit "$FAILED"
