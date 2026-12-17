output "log_group" {
  value = aws_cloudwatch_log_group.app.name
}

# TODO(L14): output "cluster_name" and "service_name".
