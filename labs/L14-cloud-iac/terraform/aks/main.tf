# L14 — AKS with Terraform (validate-only in this repo: `terraform apply` costs money, see COURSE.md "Cost")
#
# Provided: the resource group. You add the cluster and the budget (EXERCISE.md, step 2).

resource "azurerm_resource_group" "this" {
  name     = "rg-${var.prefix}-aks"
  location = var.location
  tags     = var.tags
}

# TODO(L14): azurerm_kubernetes_cluster "this"
#   - name aks-<prefix>, dns_prefix <prefix>, Free tier
#   - system node pool "system": var.node_vm_size, autoscaling 1..2 nodes
#   - SystemAssigned identity, Azure CNI overlay network, OIDC issuer + workload identity on
#   - azurerm 5.x requires a node_provisioning_profile block: mode "Manual" (you manage the node pools)
#   - tags = var.tags

# TODO(L14): azurerm_consumption_budget_resource_group "this"
#   - amount = var.monthly_budget_eur, monthly, notifications at 50 % and 90 % to var.budget_email
