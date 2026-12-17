# L14 — Azure Function (Java 21, Flex Consumption) that would pull the ECB daily FX rates on a timer.
# Validate-only in this repo. Provided: the resource group. You add storage, plan and function app.

resource "azurerm_resource_group" "this" {
  name     = "rg-${var.prefix}"
  location = var.location
  tags     = var.tags
}

# TODO(L14): azurerm_storage_account "fn"   (name = "st${var.prefix}", Standard LRS, TLS 1.2 minimum,
#            no public blob access, tags)
# TODO(L14): azurerm_storage_container "deploy"   (private; Flex Consumption deploys the package here)
# TODO(L14): azurerm_service_plan "fn"   (Linux, sku FC1 = Flex Consumption)
# TODO(L14): azurerm_function_app_flex_consumption "fn"
#            - runtime java 21, HTTPS only, instance memory 2048 MB, max 10 instances
#            - deployment storage = the container above, authenticated with the app's system-assigned identity
#            - app setting FX_SOURCE_URL = var.fx_source_url
