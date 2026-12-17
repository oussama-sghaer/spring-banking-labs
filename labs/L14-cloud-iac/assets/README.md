# L14 assets

No data files: the input is infrastructure code. Nothing here needs a cloud account.

| Path | What |
|---|---|
| `terraform/aks/` | AKS stack skeleton (resource group provided; cluster, budget, validation and outputs are yours) + `tests/aks.tftest.hcl` (5 runs) |
| `terraform/function/` | Azure Function on Flex Consumption skeleton + `tests/function.tftest.hcl` (3 runs) |
| `terraform/ecs/` | AWS ECS Fargate skeleton (log group and execution role provided) + `tests/ecs.tftest.hcl` (3 runs) |
| `terraform/*/terraform.tfvars.example` | Example values; copy to `terraform.tfvars` (git-ignored) only for a real apply |
| `ansible/` | `ansible.cfg`, `inventory.ini` (the lab VM over SSH), `playbook.yml`, role `ledger_app` (defaults, templates, handler provided; tasks are yours) |
| `ansible/lab-vm/Dockerfile` | The disposable "VM": Debian trixie with SSH and Python, user `admin` with sudo, key-only login |
| `checks/run-checks.sh` | The 18 checks |

Dummy values, labelled as such: `ledger_app_db_password: lab14-dummy-not-a-secret` and the
`budget_email` default `you@example.com`. The SSH key is generated per run inside a Docker volume and deleted
with it. Provider versions (azurerm 5.16.0, aws 6.75.0), the dev-tools image and the Debian tag were checked on
2026-12-17.
