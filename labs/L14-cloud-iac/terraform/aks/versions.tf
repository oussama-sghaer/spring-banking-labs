terraform {
  required_version = ">= 1.15.0, < 2.0.0"

  required_providers {
    azurerm = {
      source  = "hashicorp/azurerm"
      version = "5.16.0" # checked on 2026-12-17
    }
  }
}

provider "azurerm" {
  features {}
  # Credentials come from `az login` (or ARM_* environment variables). Never put them in a .tf file.
}
