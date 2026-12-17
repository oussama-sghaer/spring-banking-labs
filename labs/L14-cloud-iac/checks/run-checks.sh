#!/usr/bin/env bash
# L14 acceptance checks. Nothing here touches a cloud account: Terraform plans run against mock providers
# (`terraform test`) and Ansible provisions a local container over SSH.
# Run from anywhere in Git Bash:  bash labs/L14-cloud-iac/checks/run-checks.sh
# Needs: terraform (>= 1.15), docker. Exit code = number of failed checks. KEEP_VM=1 keeps the lab VM for a look.
set -u
LAB="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$LAB"
export MSYS_NO_PATHCONV=1                      # Git Bash: do not rewrite /paths given to docker
HOSTDIR="$(pwd -W 2>/dev/null || pwd)"         # Windows path for docker -v under Git Bash
DEVTOOLS=ghcr.io/ansible/community-ansible-dev-tools:v26.11.1
VM_IMAGE=l14-lab-vm:1
FAILED=0
PASSED=0

pass() { PASSED=$((PASSED + 1)); echo "PASS  $1"; }
fail() { FAILED=$((FAILED + 1)); echo "FAIL  $1"; echo "      -> $2"; }

echo "== L14 checks"
for tool in terraform docker; do command -v "$tool" >/dev/null || { echo "missing tool: $tool"; exit 99; }; done

# --- Terraform: format, validate, and the plan-time assertions in tests/*.tftest.hcl -------------------------
for stack in aks function ecs; do
    dir="terraform/$stack"
    out=$(terraform -chdir="$dir" fmt -check -recursive 2>&1) && pass "$stack: terraform fmt" \
        || fail "$stack: terraform fmt" "run terraform fmt -recursive (files: $(echo "$out" | tr '\n' ' '))"
    if ! out=$(terraform -chdir="$dir" init -backend=false -input=false -no-color 2>&1); then
        fail "$stack: terraform init" "$(echo "$out" | grep -m2 -E 'Error|error')"; continue
    fi
    out=$(terraform -chdir="$dir" validate -no-color 2>&1) && pass "$stack: terraform validate" \
        || fail "$stack: terraform validate" "$(echo "$out" | grep -m3 -E 'Error|on ')"
    out=$(terraform -chdir="$dir" test -no-color 2>&1)
    runs=$(echo "$out" | grep -cE '^  run "')
    failed_runs=$(echo "$out" | grep -E '^  run "' | grep -vc '\.\.\. pass$')
    if [ "$runs" -gt 0 ] && [ "$failed_runs" -eq 0 ]; then
        pass "$stack: terraform test ($runs runs on a mock provider)"
    else
        fail "$stack: terraform test" "$(echo "$out" | grep -m4 -E 'run "|Error: |error_message|Reference to undeclared' | tr -s ' ')"
    fi
done

# --- Ansible: lint ------------------------------------------------------------------------------------------
out=$(docker run --rm -e ANSIBLE_CONFIG=/work/ansible.cfg -v "$HOSTDIR/ansible:/work" -w /work "$DEVTOOLS" \
        ansible-lint --profile production --nocolor 2>&1) && pass "ansible-lint (production profile)" \
    || fail "ansible-lint" "$(echo "$out" | grep -m4 -E '^[a-z-]+\[|^Failed|ERROR')"

# --- Ansible: provision the lab VM over SSH -----------------------------------------------------------------
cleanup() { docker rm -f l14-vm >/dev/null 2>&1; docker volume rm -f l14-keys >/dev/null 2>&1; docker network rm l14net >/dev/null 2>&1; }
cleanup
if ! docker build -q -t "$VM_IMAGE" ansible/lab-vm >/dev/null; then
    fail "lab VM image" "docker build ansible/lab-vm failed"; echo "== $PASSED passed, $FAILED failed"; exit "$FAILED"
fi
docker network create l14net >/dev/null
docker run -d --name l14-vm --network l14net "$VM_IMAGE" >/dev/null
# A throwaway SSH key per run, kept in a Docker volume: never on disk in the repo.
docker run --rm -v l14-keys:/keys "$DEVTOOLS" ssh-keygen -q -t ed25519 -N '' -C l14-lab -f /keys/id >/dev/null
docker run --rm -v l14-keys:/keys "$DEVTOOLS" cat /keys/id.pub \
    | docker exec -i l14-vm sh -c 'cat > /home/admin/.ssh/authorized_keys && chown admin:admin /home/admin/.ssh/authorized_keys && chmod 600 /home/admin/.ssh/authorized_keys'

play() {
    docker run --rm --network l14net -v l14-keys:/keys -e ANSIBLE_CONFIG=/work/ansible.cfg -v "$HOSTDIR/ansible:/work" -w /work "$DEVTOOLS" \
        sh -c 'mkdir -p ~/.ssh && ssh-keyscan -q l14-vm > ~/.ssh/known_hosts 2>/dev/null && ansible-playbook playbook.yml --private-key /keys/id --diff'
}
vm() { docker exec l14-vm sh -c "$1" 2>/dev/null; }

first=$(play 2>&1); rc=$?
[ $rc -eq 0 ] && pass "playbook runs against the lab VM over SSH" || fail "playbook run" "$(echo "$first" | grep -m3 -E 'fatal|ERROR|failed=')"

shell=$(vm "getent passwd ledger | cut -d: -f6,7")
[ "$shell" = "/opt/ledger:/usr/sbin/nologin" ] && pass "system user ledger (home /opt/ledger, no login shell)" \
    || fail "user ledger" "getent gives '${shell:-nothing}', expected /opt/ledger:/usr/sbin/nologin"

perms=$(vm "stat -c '%a %U %G' /opt/ledger /etc/ledger | tr '\n' ','")
[ "$perms" = "750 ledger ledger,750 root ledger," ] && pass "directories /opt/ledger and /etc/ledger with least privilege" \
    || fail "directories" "got '${perms:-nothing}', expected '750 ledger ledger,750 root ledger,'"

envfile=$(vm "stat -c '%a %U %G' /etc/ledger/app.env")
profile=$(vm "grep -c '^SPRING_PROFILES_ACTIVE=prod$' /etc/ledger/app.env")
[ "$envfile" = "640 root ledger" ] && [ "${profile:-0}" = 1 ] && pass "app.env rendered (640 root:ledger, prod profile)" \
    || fail "app.env" "got '${envfile:-missing}' and profile line count '${profile:-0}'"

unit=$(vm "grep -cE '^(User=ledger|EnvironmentFile=/etc/ledger/app.env)$' /etc/systemd/system/ledger.service")
[ "${unit:-0}" = 2 ] && pass "systemd unit installed (runs as ledger, reads app.env)" \
    || fail "systemd unit" "/etc/systemd/system/ledger.service missing or not rendered from the template"

java=$(docker exec l14-vm runuser -u ledger -- java -version 2>&1 | head -1)
[[ "$java" == *'"21.'* ]] && pass "Java 21 runtime usable by ledger ($java)" || fail "Java runtime" "runuser -u ledger -- java -version gives '${java:-nothing}'"

rendered=$(vm "test -f /etc/ledger/app.env && echo yes")
if [ "$rendered" != yes ]; then
    fail "secret stays out of the output" "app.env is not rendered yet, so there is nothing to protect"
elif echo "$first" | grep -q 'lab14-dummy-not-a-secret'; then
    fail "secret stays out of the output" "the DB password appears in the playbook output (--diff): use no_log on that task"
else
    pass "secret stays out of the output (--diff)"
fi

second=$(play 2>&1)
changed=$(echo "$second" | grep -oE 'l14-vm +: ok=[0-9]+ +changed=[0-9]+' | grep -oE 'changed=[0-9]+')
[ "$changed" = "changed=0" ] && [ "$rendered" = yes ] && pass "idempotent: second run reports changed=0" \
    || fail "idempotent" "second run: ${changed:-no recap}, role tasks present: ${rendered:-no} ($(echo "$second" | grep -m3 -E '^changed:' | tr '\n' ' '))"

[ "${KEEP_VM:-0}" = 1 ] || cleanup
echo "== $PASSED passed, $FAILED failed"
exit "$FAILED"
