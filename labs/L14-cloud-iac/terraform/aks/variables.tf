variable "location" {
  description = "Azure region. West Europe and France Central are close to Tunisia."
  type        = string
  default     = "westeurope"
}

variable "prefix" {
  description = "Short name used in every resource name."
  type        = string
  default     = "l14"
}

variable "node_vm_size" {
  description = "VM size of the system node pool. Only small burstable sizes are allowed in this lab (cost)."
  type        = string
  default     = "Standard_B2s_v2"
  # TODO(L14): add a validation block that only accepts Standard_B2s_v2 and Standard_B2ms_v2.
}

variable "monthly_budget_eur" {
  description = "Monthly budget for the resource group; you get an e-mail at 50 % and 90 %."
  type        = number
  default     = 10
}

variable "budget_email" {
  description = "Where budget alerts go. Set it in terraform.tfvars (git-ignored), never in a committed file."
  type        = string
  default     = "you@example.com"
}

variable "tags" {
  description = "Tags on every resource. auto-delete reminds you (and Azure Policy, if you add one) to destroy it."
  type        = map(string)
  default = {
    project     = "spring-banking-labs"
    lab         = "L14"
    cost-center = "learning"
    auto-delete = "true"
  }
}
