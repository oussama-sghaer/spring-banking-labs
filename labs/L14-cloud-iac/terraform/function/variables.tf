variable "location" {
  description = "Azure region."
  type        = string
  default     = "westeurope"
}

variable "prefix" {
  description = "Short name used in every resource name. Storage account names allow 3-24 lowercase letters and digits."
  type        = string
  default     = "l14fx"
}

variable "fx_source_url" {
  description = "Public ECB daily reference rates (free to use, credit the source)."
  type        = string
  default     = "https://www.ecb.europa.eu/stats/eurofxref/eurofxref-daily.xml"
}

variable "tags" {
  description = "Tags on every resource."
  type        = map(string)
  default = {
    project     = "spring-banking-labs"
    lab         = "L14"
    cost-center = "learning"
    auto-delete = "true"
  }
}
