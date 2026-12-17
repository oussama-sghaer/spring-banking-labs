# L14 — one service on AWS ECS Fargate. Validate-only in this repo.
# Provided: the log group and the task execution role. You add the cluster, task definition and service.

resource "aws_cloudwatch_log_group" "app" {
  name              = "/ecs/${var.prefix}-app"
  retention_in_days = 7
}

resource "aws_iam_role" "execution" {
  name = "${var.prefix}-ecs-execution"
  assume_role_policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Effect    = "Allow"
      Principal = { Service = "ecs-tasks.amazonaws.com" }
      Action    = "sts:AssumeRole"
    }]
  })
}

resource "aws_iam_role_policy_attachment" "execution" {
  role       = aws_iam_role.execution.name
  policy_arn = "arn:aws:iam::aws:policy/service-role/AmazonECSTaskExecutionRolePolicy"
}

# TODO(L14): aws_ecs_cluster "this"   (name <prefix>-cluster, Container Insights enabled)
# TODO(L14): aws_ecs_task_definition "app"
#            - family <prefix>-app, FARGATE, awsvpc, 256 CPU units, 512 MiB, Linux X86_64
#            - execution role above; one container "app": var.image, port var.container_port,
#              read-only root filesystem, logs to the group above with the awslogs driver
# TODO(L14): aws_ecs_service "app"   (FARGATE, desired_count 1, var.subnet_ids, public IP for the lab,
#            deployment circuit breaker with rollback)
