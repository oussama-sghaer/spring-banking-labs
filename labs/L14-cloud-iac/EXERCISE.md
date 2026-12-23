# L14 — Cloud and infrastructure as code: exercise

## Goal

Write the Terraform for three small cloud deployments (an AKS cluster with a budget, a Java Azure Function on
Flex Consumption, one container on AWS ECS Fargate) and prove them with `terraform test` against mock
providers. Then write an Ansible role that turns a fresh Linux VM into a host for the ledger service, prove
it is idempotent and keeps its secret out of the logs. No cloud account is needed; applying for real is an
optional, paid stretch you decide on.

## Before you start

- Work on a branch, with a pull request at the end: [way of working](../../docs/WAY-OF-WORKING.md).
- Tools (exact versions checked 2026-12-17): Terraform 1.15 or newer (`winget install Hashicorp.Terraform`;
  latest 1.17.3), Docker Desktop. The Ansible tools run in the official container
  `ghcr.io/ansible/community-ansible-dev-tools:v26.11.1` (ansible-core 2.22.0, ansible-lint 26.11.1), so nothing
  else to install on Windows.
- First run downloads the azurerm 5.16.0 and aws 6.75.0 providers (several hundred MB; aws is the slow one) and
  builds the lab VM image from `debian:trixie-20261123-slim`.
- Run the checks (Git Bash, from the repository root):

  ```bash
  bash labs/L14-cloud-iac/checks/run-checks.sh        # 18 checks; on the skeleton 8 pass, 10 fail
  ```

## The contract

**Terraform** (`terraform/<stack>/`; your code goes into `main.tf` and `outputs.tf`, the TODO comments list the
details; the tests in `tests/*.tftest.hcl` are the contract and must not change):

| Stack | Must plan with |
|---|---|
| `aks` | `azurerm_kubernetes_cluster.this`: name `aks-<prefix>`, Free tier, system pool autoscaling 1..2 on `var.node_vm_size`, system-assigned identity, Azure CNI overlay, OIDC issuer + workload identity, `var.tags`; a validation on `node_vm_size` (only `Standard_B2s_v2`, `Standard_B2ms_v2`); `azurerm_consumption_budget_resource_group.this`: monthly, `var.monthly_budget_eur`, notifications at 50 and 90 %; outputs `cluster_name` and sensitive `kube_config` |
| `function` | `azurerm_storage_account.fn` (`st<prefix>`, LRS, TLS1_2, no public blobs), private `azurerm_storage_container.deploy`, `azurerm_service_plan.fn` (Linux, `FC1`), `azurerm_function_app_flex_consumption.fn` (java 21, HTTPS only, 10 × 2048 MB max, deployment storage with `SystemAssignedIdentity`, system identity, app setting `FX_SOURCE_URL`) |
| `ecs` | `aws_ecs_cluster.this` (`<prefix>-cluster`, Container Insights on), `aws_ecs_task_definition.app` (FARGATE, awsvpc, 256 / 512, container `app` with read-only root filesystem, port `var.container_port`, `awslogs`), `aws_ecs_service.app` (FARGATE, 1 task, circuit breaker with rollback) |

Every stack must also pass `terraform fmt -check` and `terraform validate`.

**Ansible** (`ansible/roles/ledger_app/tasks/main.yml`; defaults, templates, handler and playbook are provided).
After `ansible-playbook playbook.yml` against the lab VM:

| On the VM | Expected |
|---|---|
| user `ledger` | system user, home `/opt/ledger`, shell `/usr/sbin/nologin` |
| `/opt/ledger` / `/etc/ledger` | `750 ledger:ledger` / `750 root:ledger` |
| `/etc/ledger/app.env` | from `app.env.j2`, `640 root:ledger`, contains `SPRING_PROFILES_ACTIVE=prod` |
| `/etc/systemd/system/ledger.service` | from `ledger.service.j2` (`User=ledger`, `EnvironmentFile=/etc/ledger/app.env`) |
| Java | `java -version` as `ledger` reports 21 |
| output | the dummy DB password never appears, even with `--diff` |
| second run | `changed=0` |
| lint | `ansible-lint --profile production` passes |

The lab VM is a Debian container (`ansible/lab-vm/Dockerfile`) that the checks start on a Docker network and
reach over SSH as `admin` with a throwaway key; systemd does not run in it, so the provided handler skips the
restart there (`ansible_facts.service_mgr`).

## Steps

1. Read `terraform/aks/tests/aks.tftest.hcl` and run `terraform -chdir=labs/L14-cloud-iac/terraform/aks test`:
   every run fails on "Reference to undeclared resource". That is your to-do list.
2. AKS: the cluster, the budget (`time_period` needs a `start_date` on the first of a month; `dynamic
   "notification"` for the two thresholds), the variable validation, the two outputs. azurerm 5.x also needs a
   `node_provisioning_profile` block. Iterate with `terraform validate` and `terraform test`.
3. Function: storage, private container, `FC1` plan, Flex Consumption app. The deployment container endpoint is
   the account's `primary_blob_endpoint` followed by the container name.
4. ECS: cluster, task definition (`container_definitions = jsonencode([...])`), service. Use `var.subnet_ids`
   and a public IP (lab only; production tasks sit in private subnets behind a load balancer).
5. `terraform fmt -recursive` on each folder; run the checks: the Terraform part should be 9/9.
6. Ansible: write the five tasks described in `tasks/main.yml` with `ansible.builtin` modules. Run the checks;
   `KEEP_VM=1` keeps the VM so you can look: `docker exec -it l14-vm bash`. Remove it with
   `docker rm -f l14-vm && docker network rm l14net && docker volume rm l14-keys`.
7. Make the second run report `changed=0` and the password disappear from the `--diff` output.
8. Optional, costs money, your decision: apply one stack in your own subscription (section 5 of COURSE.md),
   screenshot, then `terraform destroy` the same day.

## Done when

- [ ] `bash labs/L14-cloud-iac/checks/run-checks.sh` ends with `18 passed, 0 failed`.
- [ ] Each folder's `.terraform.lock.hcl` is committed; no state, plan or tfvars file is.
- [ ] `README.md` explains in your words: what a mock-provider test proves and what it cannot, why a managed or
      workload identity beats a secret, Flex Consumption vs Fargate vs AKS for a small job, and what makes the
      role idempotent.
- [ ] If you applied anything: the destroy output, and the empty resource group or cluster list as proof.
- [ ] Merged into `main` through your own pull request.

## Measure and record (README.md)

| Metric | How |
|---|---|
| Plan size | Resources to add per stack (`terraform test -verbose` prints the plans) |
| Ansible run time | First run vs second run (`time bash checks/run-checks.sh` or `ANSIBLE_CALLBACKS_ENABLED=profile_tasks`) |
| Idempotence | `changed=` of the second run |
| Estimated monthly cost | Pricing calculator for the AKS and Fargate stacks as written (region, date) |

## Stretch goals

- A remote backend block (`azurerm` backend in a storage account) with `use_azuread_auth = true`, kept commented
  until you really apply.
- Turn the AKS stack into a module with inputs and outputs, and call it from an `envs/dev` root.
- Write the Java timer function that reads `FX_SOURCE_URL`, parses the ECB XML and logs the EUR/USD rate
  (Azure Functions Java library, `@TimerTrigger`); run it locally with Azure Functions Core Tools.
- Ansible: move `ledger_app_db_password` into an `ansible-vault` file; add a Molecule scenario for the role.
- A GitHub Actions job that runs `fmt -check`, `validate` and `test` on every pull request.

## How to verify

The checks start red. Expected first output on the skeleton:

```text
PASS  aks: terraform fmt
PASS  aks: terraform validate
FAIL  aks: terraform test
      ->  run "cluster_is_small_free_and_tagged"... fail Error: Reference to undeclared resource ...
...
PASS  ansible-lint (production profile)
PASS  playbook runs against the lab VM over SSH
FAIL  user ledger
      -> getent gives 'nothing', expected /opt/ledger:/usr/sbin/nologin
...
FAIL  secret stays out of the output
      -> app.env is not rendered yet, so there is nothing to protect
FAIL  idempotent
== 8 passed, 10 failed
```
