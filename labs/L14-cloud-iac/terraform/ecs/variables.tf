variable "region" {
  description = "AWS region. eu-west-3 (Paris) or eu-south-1 (Milan) are close to Tunisia."
  type        = string
  default     = "eu-west-3"
}

variable "prefix" {
  description = "Short name used in every resource name."
  type        = string
  default     = "l14"
}

variable "image" {
  description = "Container image of the service (for example the L12 account-info image pushed to ECR)."
  type        = string
  default     = "public.ecr.aws/docker/library/nginx:1.29.4-alpine"
}

variable "container_port" {
  description = "Port the container listens on."
  type        = number
  default     = 8080
}

variable "subnet_ids" {
  description = "Subnets for the tasks. Default-VPC public subnets are enough for a lab."
  type        = list(string)
  default     = ["subnet-00000000000000001"]
}

variable "tags" {
  description = "Tags on every resource (through the provider's default_tags)."
  type        = map(string)
  default = {
    project     = "spring-banking-labs"
    lab         = "L14"
    cost-center = "learning"
    auto-delete = "true"
  }
}
