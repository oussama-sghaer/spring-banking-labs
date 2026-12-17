# Acceptance checks for the ECS Fargate configuration, planned against a MOCK provider (no account, no cost).

mock_provider "aws" {}

run "cluster_has_container_insights" {
  command = plan

  assert {
    condition     = aws_ecs_cluster.this.name == "l14-cluster"
    error_message = "Cluster name <prefix>-cluster."
  }
  assert {
    condition     = one([for s in aws_ecs_cluster.this.setting : s.value if s.name == "containerInsights"]) == "enabled"
    error_message = "Enable Container Insights on the cluster."
  }
}

run "task_definition_is_small_fargate_and_hardened" {
  command = plan

  assert {
    condition = (aws_ecs_task_definition.app.requires_compatibilities == toset(["FARGATE"])
      && aws_ecs_task_definition.app.network_mode == "awsvpc"
    && aws_ecs_task_definition.app.cpu == "256" && aws_ecs_task_definition.app.memory == "512")
    error_message = "FARGATE, awsvpc, 256 CPU units, 512 MiB (the smallest size)."
  }
  assert {
    condition     = jsondecode(aws_ecs_task_definition.app.container_definitions)[0].readonlyRootFilesystem == true
    error_message = "The container must run with a read-only root filesystem."
  }
  assert {
    condition     = jsondecode(aws_ecs_task_definition.app.container_definitions)[0].portMappings[0].containerPort == 8080
    error_message = "Map var.container_port."
  }
  assert {
    condition     = jsondecode(aws_ecs_task_definition.app.container_definitions)[0].logConfiguration.logDriver == "awslogs"
    error_message = "Send logs to CloudWatch with the awslogs driver."
  }
}

run "service_runs_one_task_with_rollback" {
  command = plan

  assert {
    condition     = aws_ecs_service.app.launch_type == "FARGATE" && aws_ecs_service.app.desired_count == 1
    error_message = "One FARGATE task."
  }
  assert {
    condition     = aws_ecs_service.app.deployment_circuit_breaker[0].enable && aws_ecs_service.app.deployment_circuit_breaker[0].rollback
    error_message = "Turn on the deployment circuit breaker with rollback."
  }
}
