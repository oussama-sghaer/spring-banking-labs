terraform {
  required_version = ">= 1.15.0, < 2.0.0"

  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "6.75.0" # checked on 2026-12-17
    }
  }
}

provider "aws" {
  region = var.region
  # Credentials come from `aws configure sso` / environment variables. Never put them in a .tf file.
  default_tags {
    tags = var.tags
  }
}
