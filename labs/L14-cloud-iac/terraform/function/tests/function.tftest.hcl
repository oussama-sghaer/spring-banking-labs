# Acceptance checks for the Function App configuration, planned against a MOCK provider (no account, no cost).

mock_provider "azurerm" {}

run "storage_is_private_and_cheap" {
  command = plan

  assert {
    condition     = azurerm_storage_account.fn.name == "stl14fx" && azurerm_storage_account.fn.account_replication_type == "LRS"
    error_message = "Storage account st<prefix>, locally redundant (cheapest)."
  }
  assert {
    condition     = azurerm_storage_account.fn.min_tls_version == "TLS1_2" && azurerm_storage_account.fn.allow_nested_items_to_be_public == false
    error_message = "TLS 1.2 minimum and no public blob access."
  }
  assert {
    condition     = azurerm_storage_container.deploy.container_access_type == "private"
    error_message = "The deployment container must be private."
  }
}

run "function_app_is_flex_consumption_java_21" {
  command = plan

  assert {
    condition     = azurerm_service_plan.fn.os_type == "Linux" && azurerm_service_plan.fn.sku_name == "FC1"
    error_message = "Use a Linux FC1 (Flex Consumption) plan: pay per execution, scales to zero."
  }
  assert {
    condition     = azurerm_function_app_flex_consumption.fn.runtime_name == "java" && azurerm_function_app_flex_consumption.fn.runtime_version == "21"
    error_message = "Runtime java 21."
  }
  assert {
    condition     = azurerm_function_app_flex_consumption.fn.maximum_instance_count == 10 && azurerm_function_app_flex_consumption.fn.instance_memory_in_mb == 2048
    error_message = "Cap the scale-out at 10 instances of 2048 MB (a cost guard)."
  }
  assert {
    condition     = azurerm_function_app_flex_consumption.fn.https_only
    error_message = "HTTPS only."
  }
}

run "function_app_uses_identity_and_reads_the_fx_url_from_settings" {
  command = plan

  assert {
    condition     = azurerm_function_app_flex_consumption.fn.storage_authentication_type == "SystemAssignedIdentity"
    error_message = "Authenticate to the deployment storage with the app's managed identity, not a connection string."
  }
  assert {
    condition     = azurerm_function_app_flex_consumption.fn.identity[0].type == "SystemAssigned"
    error_message = "The app needs a system-assigned identity."
  }
  assert {
    condition     = azurerm_function_app_flex_consumption.fn.app_settings["FX_SOURCE_URL"] == "https://www.ecb.europa.eu/stats/eurofxref/eurofxref-daily.xml"
    error_message = "app_settings must carry FX_SOURCE_URL from var.fx_source_url."
  }
}
