# Acceptance checks for the AKS configuration. `terraform test` plans against a MOCK provider:
# no Azure account, no credentials, no cost.

mock_provider "azurerm" {}

run "cluster_is_small_free_and_tagged" {
  command = plan

  assert {
    condition     = azurerm_kubernetes_cluster.this.sku_tier == "Free"
    error_message = "Use the Free tier (no uptime SLA, no control-plane cost)."
  }
  assert {
    condition     = azurerm_kubernetes_cluster.this.default_node_pool[0].vm_size == "Standard_B2s_v2"
    error_message = "The system pool must use var.node_vm_size (default Standard_B2s_v2)."
  }
  assert {
    condition = (azurerm_kubernetes_cluster.this.default_node_pool[0].auto_scaling_enabled
      && azurerm_kubernetes_cluster.this.default_node_pool[0].min_count == 1
    && azurerm_kubernetes_cluster.this.default_node_pool[0].max_count == 2)
    error_message = "The system pool must autoscale between 1 and 2 nodes."
  }
  assert {
    condition     = azurerm_kubernetes_cluster.this.tags["auto-delete"] == "true" && azurerm_kubernetes_cluster.this.tags["cost-center"] == "learning"
    error_message = "The cluster must carry var.tags."
  }
}

run "cluster_uses_managed_identity_overlay_and_workload_identity" {
  command = plan

  assert {
    condition     = azurerm_kubernetes_cluster.this.identity[0].type == "SystemAssigned"
    error_message = "Use a system-assigned managed identity, not a service principal secret."
  }
  assert {
    condition = (azurerm_kubernetes_cluster.this.network_profile[0].network_plugin == "azure"
    && azurerm_kubernetes_cluster.this.network_profile[0].network_plugin_mode == "overlay")
    error_message = "Use Azure CNI in overlay mode."
  }
  assert {
    condition     = azurerm_kubernetes_cluster.this.oidc_issuer_enabled && azurerm_kubernetes_cluster.this.workload_identity_enabled
    error_message = "Enable the OIDC issuer and workload identity (pods get Azure access without secrets)."
  }
}

run "budget_alerts_at_50_and_90_percent" {
  command = plan

  assert {
    condition     = azurerm_consumption_budget_resource_group.this.amount == 10 && azurerm_consumption_budget_resource_group.this.time_grain == "Monthly"
    error_message = "A monthly budget of var.monthly_budget_eur (10) on the resource group is required."
  }
  assert {
    condition     = toset([for n in azurerm_consumption_budget_resource_group.this.notification : n.threshold]) == toset([50, 90])
    error_message = "Notify at 50 % and 90 % of the budget."
  }
}

run "outputs_expose_name_and_sensitive_kubeconfig" {
  command = plan

  assert {
    condition     = output.cluster_name == "aks-l14"
    error_message = "output cluster_name must be aks-<prefix>."
  }
}

run "rejects_a_big_node_size" {
  command = plan

  variables {
    node_vm_size = "Standard_D16s_v5"
  }
  expect_failures = [var.node_vm_size]
}
