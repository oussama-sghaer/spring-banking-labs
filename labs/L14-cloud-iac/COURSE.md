# L14 — Cloud and infrastructure as code (Terraform on Azure AKS and Functions, AWS ECS Fargate, Ansible): course

> Read this before EXERCISE.md. Time: about 4 hours of reading and trying the examples.
> Tools: Terraform 1.15+ (azurerm provider 5.16.0, aws provider 6.75.0), Ansible core 2.22 with ansible-lint 26.11,
> Docker. Nothing in this lab needs a cloud account: the checks plan against mock providers and provision a
> local container. Applying to a real subscription is optional, costs money, and is your decision (section 5).

## 1. Why it exists

A bank cannot rebuild its platform by clicking in a portal: every change to a cluster, a firewall rule or
a database must be reviewed, repeatable and auditable (DORA asks for documented, tested ICT change
management). **Infrastructure as code (IaC)** writes the infrastructure in text files that go through the
same pull requests, reviews and pipelines as the application. **Terraform** declares cloud resources
(what should exist); **Ansible** configures machines (what should be installed and how). Banks in Europe and
North Africa mostly run Azure or AWS next to their own data centres, so job offers ask for Terraform, AKS or
EKS/ECS, and "Linux + Ansible" for the VMs that still run core systems.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Provider | Terraform plugin that talks to one API (azurerm, aws, kubernetes); pinned to an exact version |
| Resource / data source | Something Terraform creates and owns / something it only reads |
| State | Terraform's record of what it created (`terraform.tfstate`); in a team: a remote backend with locking (Azure Storage, S3) |
| Plan / apply / destroy | Show the diff / make it real / delete everything in the state |
| Module | A reusable folder of `.tf` files with inputs (variables) and outputs |
| Lock file | `.terraform.lock.hcl`: exact provider versions and checksums; committed |
| `terraform test` | Runs `*.tftest.hcl` files: plans (or applies) and checks assertions; `mock_provider` fakes the API |
| AKS | Azure Kubernetes Service: Azure runs the control plane, you pay for the node VMs |
| Managed identity / workload identity | An Azure identity without a secret, for a resource / for a Kubernetes pod (OIDC federation) |
| Azure Functions Flex Consumption | Serverless plan (FC1): pay per execution and memory, scales to zero, deploys from a storage container |
| ECS Fargate | AWS containers without managing servers: you declare a task definition (CPU, memory, image) and a service |
| Task definition / service | ECS: what to run (containers, sizes, roles) / how many copies to keep running and how to deploy them |
| Inventory / playbook / role | Ansible: which hosts / which tasks on which hosts / a reusable bundle of tasks, templates and defaults |
| Idempotence | Running again changes nothing when nothing needs to change (`changed=0`) |
| Drift | The real infrastructure no longer matches the code (someone clicked in the portal) |

## 3. How it works

```mermaid
flowchart LR
    subgraph repo[git repository]
      TF[terraform/*.tf] --> T[tests/*.tftest.hcl]
      AN[ansible/ playbook + role]
    end
    TF -->|terraform plan| P[diff against state]
    P -->|terraform apply after review| AZ[(Azure: AKS, Function App)]
    P -->|terraform apply| AWS[(AWS: ECS Fargate)]
    T -->|mock_provider: no account, no cost| OK[assertions]
    AN -->|SSH| VM[Linux VM: user, files, Java, systemd]
```

### 3.1 Terraform's model

You describe the **desired state**; Terraform builds a dependency graph from the references between
resources (`azurerm_resource_group.this.name`), compares it with the **state file** and the real API, and
prints a **plan**: create, update in place, or destroy and recreate. Nothing changes until `apply`.
In a team the state lives in a remote backend with locking, because it holds every resource id (and
sometimes secrets): never commit it, never edit it by hand.

Versions: pin providers exactly and commit the lock file, so that a plan next month uses the same code.
`terraform fmt` and `terraform validate` run in CI on every pull request; `plan` output is attached to the
review; `apply` runs from the pipeline, not from a laptop.

### 3.2 Testing infrastructure without a cloud

`terraform test` (Terraform 1.6+, mock providers 1.7+) runs `run` blocks from `*.tftest.hcl` files. With
`command = plan` and `mock_provider "azurerm" {}`, Terraform builds the full plan with fake values for the
computed attributes and checks your `assert` blocks: the right SKU, tags, sizes, identities. `expect_failures`
proves a **validation** rejects bad input. This is what the lab checks use. It does not prove that Azure
accepts the configuration (quota, region availability, API rules): only a real plan or apply does, which is
why teams add a nightly apply-and-destroy in a sandbox subscription.

### 3.3 AKS in Terraform

The essentials of a small, safe cluster:

- **Free tier** (no control-plane SLA, no control-plane cost) for labs; Standard tier in production.
- **System node pool** with autoscaling 1-2 nodes of a burstable size (B-series v2) for labs.
- **System-assigned managed identity**: the cluster manages its own credentials; no service principal secret.
- **Azure CNI overlay**: pods get IPs from a private overlay range, so the VNet does not run out of addresses.
- **OIDC issuer + workload identity**: a pod exchanges its Kubernetes token for an Azure token and reads Key Vault
  without any secret in the cluster.
- azurerm 5.x asks for a `node_provisioning_profile` block: `mode = "Manual"` means you manage node pools
  (`Auto` would turn on node auto-provisioning).
- A **budget** on the resource group with e-mail alerts: the cheapest guard against forgetting a cluster.

### 3.4 Azure Functions (Flex Consumption) and ECS Fargate

Both run code without VMs, at two levels. **Functions** run a method on a trigger (HTTP, timer, queue);
the Flex Consumption plan (`FC1`) bills per execution and memory, scales to zero, caps scale-out with
`maximum_instance_count`, and deploys the package from a blob container that the app reads with its
managed identity. A timer function that pulls the ECB daily FX rates (public, free to use with credit) is the
classic small banking job. **ECS Fargate** runs a container image you already have: a task definition fixes
CPU (256 = a quarter vCPU), memory, image, ports, logs and roles; a service keeps `desired_count` copies
running and, with the **deployment circuit breaker**, rolls back a deployment whose tasks keep failing.

### 3.5 Ansible

Ansible connects over **SSH** (no agent on the VM), runs **modules** (`ansible.builtin.apt`, `user`, `file`,
`template`, `systemd_service`) that each describe a state, and reports `ok` (already right) or `changed`.
Good roles are **idempotent**, use fully-qualified module names, prefix their variables with the role name,
keep secrets in **ansible-vault** files and hide them with `no_log: true`, and restart services through
**handlers** only when a file really changed. `ansible-lint --profile production` checks all of that.

## 4. Annotated examples

### 4.1 A variable with validation, and a test that proves it

```hcl
variable "node_vm_size" {
  type    = string
  default = "Standard_B2s_v2"
  validation {
    condition     = contains(["Standard_B2s_v2", "Standard_B2ms_v2"], var.node_vm_size)
    error_message = "Only small burstable sizes in this lab."
  }
}
```

```hcl
mock_provider "azurerm" {}

run "rejects_a_big_node_size" {
  command = plan
  variables { node_vm_size = "Standard_D16s_v5" }
  expect_failures = [var.node_vm_size]          # the test passes only if the validation fails
}
```

### 4.2 Notifications from a list (`dynamic` block)

```hcl
dynamic "notification" {
  for_each = [50, 90]
  content {
    threshold      = notification.value
    operator       = "GreaterThan"
    contact_emails = [var.budget_email]
  }
}
```

### 4.3 An idempotent Ansible task with a handler

```yaml
- name: Render app.env
  ansible.builtin.template:
    src: app.env.j2
    dest: /etc/ledger/app.env
    owner: root
    group: ledger
    mode: "0640"           # the service reads it through its group; nobody else can
  no_log: true             # the file holds a password: keep it out of logs and --diff output
  notify: Restart ledger   # the handler runs once, at the end, only if the file changed
```

### 4.4 Commands

```bash
terraform -chdir=terraform/aks init -backend=false   # providers only, no state backend
terraform -chdir=terraform/aks fmt -recursive
terraform -chdir=terraform/aks validate
terraform -chdir=terraform/aks test                  # the plan-time assertions, mock provider
ansible-lint --profile production                    # in ansible/ (the checks run it in the dev-tools container)
ansible-playbook playbook.yml --check --diff         # dry run: what would change
```

## 5. Cost and safety (read before any real apply)

- Real `apply` is **optional** in this lab and needs your own subscription or account. Nothing here creates one.
- Rough order of magnitude for a day: AKS Free tier with one B2s_v2 node, a few euros; Flex Consumption, close to
  zero at low volume; Fargate 0.25 vCPU / 0.5 GB, cents per hour plus public IPv4 and CloudWatch. Check the
  current prices in the Azure and AWS pricing calculators for your region before you apply: they change.
- Set the budget (AKS stack) before anything else; on AWS, create a billing alarm in the console first.
- **Always `terraform destroy` the same day** and check in the portal that the resource group is gone
  (AKS also creates a second `MC_...` resource group for the nodes; destroy removes it with the cluster).
- Never commit `terraform.tfvars`, state files, kubeconfigs or keys (the lab's `.gitignore` covers them).

## 6. Common mistakes

| Mistake | Consequence | Fix |
|---|---|---|
| Provider without a pinned version | A new major version changes the plan under you | Exact version + committed lock file |
| State file in git or on one laptop | Secrets leak; two people apply over each other | Remote backend with locking |
| Clicking a fix in the portal | Drift: the next apply reverts it, or fails | Change the code, plan, apply |
| Service principal secrets in variables | Secret to rotate and leak | Managed identity / workload identity / OIDC from the pipeline |
| No budget, no destroy | A forgotten cluster bills all month | Budget alerts + destroy + `auto-delete` tag |
| `command`/`shell` tasks in Ansible | Not idempotent, always `changed` | Use the module that describes the state |
| Passwords in playbook output | They end up in CI logs | `no_log: true`, ansible-vault |
| Public blob access / old TLS on storage | Data exposure, audit finding | `allow_nested_items_to_be_public = false`, `TLS1_2` |

## 7. Interview questions

1. **What is in Terraform state and why does it matter?** The mapping from code to real resource ids and their attributes; it drives the plan, may hold secrets, so it lives in a locked, encrypted remote backend.
2. **Plan shows "must be replaced" on a database. What do you do?** Find the attribute forcing replacement, avoid it (or use `lifecycle { prevent_destroy = true }`), and never apply a replace of stateful resources without a migration plan.
3. **How do you test Terraform code?** fmt/validate/lint in CI, `terraform test` with mocks for logic, plan review, and an apply-destroy run in a sandbox subscription.
4. **Terraform vs Ansible?** Terraform provisions resources declaratively with state; Ansible configures hosts procedurally-but-idempotently without state. Often both: Terraform creates the VM, Ansible configures it.
5. **How do pods on AKS reach Key Vault without secrets?** Workload identity: the cluster's OIDC issuer signs the pod's service-account token, Azure AD trusts it through a federated credential, the pod gets an Azure token.
6. **AKS vs ECS Fargate vs Azure Functions for a payment notifier?** Functions for event-driven short jobs; Fargate for a long-running container without a cluster to run; AKS when you already run many services and need Kubernetes features.
7. **What is idempotence and how do you prove it?** Running twice gives the same state; the second run reports `changed=0` (the lab checks it).
8. **How do you keep cloud costs under control in a team?** Tags (cost centre, owner, auto-delete), budgets and alerts, small SKUs in non-prod, scale to zero, scheduled shutdown, destroy of ephemeral environments.
9. **How do you handle secrets in Ansible?** ansible-vault (or a secret manager lookup), `no_log`, files with tight modes and owners, never in inventory in clear text.
10. **What does the ECS deployment circuit breaker do?** Stops a deployment whose tasks fail to reach steady state and, with rollback on, returns to the last working task definition.

## 8. Further reading (in this order)

1. HashiCorp, "Provision an AKS cluster": https://developer.hashicorp.com/terraform/tutorials/kubernetes/aks
2. Terraform tests and mocks: https://developer.hashicorp.com/terraform/language/tests and https://developer.hashicorp.com/terraform/language/tests/mocking
3. azurerm provider docs (5.x): https://registry.terraform.io/providers/hashicorp/azurerm/latest/docs
4. AKS workload identity: https://learn.microsoft.com/azure/aks/workload-identity-overview
5. Azure Functions Flex Consumption: https://learn.microsoft.com/azure/azure-functions/flex-consumption-plan
6. AWS Fargate for ECS: https://docs.aws.amazon.com/AmazonECS/latest/developerguide/AWS_Fargate.html
7. Ansible user guide and best practices: https://docs.ansible.com/ and ansible-lint rules: https://ansible.readthedocs.io/projects/lint/rules/
8. AZ-104 study guide (ties to your Azure course): https://aka.ms/AZ104-StudyGuide
