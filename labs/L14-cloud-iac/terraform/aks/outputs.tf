output "resource_group_name" {
  value = azurerm_resource_group.this.name
}

# TODO(L14): output "cluster_name" and a sensitive output "kube_config" (the raw kubeconfig).
