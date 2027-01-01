# =============================================================================
# Terraform Variables
# Yucale Service - EC2 Minimal Configuration
# =============================================================================

# -----------------------------------------------------------------------------
# General Settings
# -----------------------------------------------------------------------------

variable "project_name" {
  description = "Project name used for resource naming"
  type        = string
  default     = "yucale"
}

variable "environment" {
  description = "Environment name (dev, staging, prod)"
  type        = string
  default     = "dev"

  validation {
    condition     = contains(["dev", "staging", "prod"], var.environment)
    error_message = "Environment must be one of: dev, staging, prod."
  }
}

variable "aws_region" {
  description = "AWS region for resources"
  type        = string
  default     = "ap-northeast-1"
}

# -----------------------------------------------------------------------------
# VPC Settings
# -----------------------------------------------------------------------------

variable "vpc_cidr" {
  description = "CIDR block for VPC"
  type        = string
  default     = "10.0.0.0/16"
}

variable "public_subnet_cidr" {
  description = "CIDR block for public subnet"
  type        = string
  default     = "10.0.1.0/24"
}

# -----------------------------------------------------------------------------
# EC2 Settings
# -----------------------------------------------------------------------------

variable "instance_type" {
  description = "EC2 instance type (ARM-based Graviton)"
  type        = string
  default     = "t4g.micro"
}

variable "root_volume_size" {
  description = "Root EBS volume size in GB (must be >= the AMI snapshot size; Amazon Linux 2023 ARM requires >= 30). 30GB is within the EBS free tier."
  type        = number
  default     = 30
}

variable "key_pair_name" {
  description = "Name of the SSH key pair (optional, leave empty to disable SSH)"
  type        = string
  default     = ""
}

# -----------------------------------------------------------------------------
# Application Settings
# -----------------------------------------------------------------------------

variable "app_port" {
  description = "Port exposed by the application (Next.js)"
  type        = number
  default     = 3000
}

variable "admin_email" {
  description = "Admin email address for initial admin user"
  type        = string
  default     = ""

  validation {
    condition     = var.admin_email == "" || can(regex("^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$", var.admin_email))
    error_message = "admin_email must be a valid email address format."
  }
}

variable "discord_webhook_url" {
  description = "Discord webhook URL for notifications"
  type        = string
  default     = ""
  sensitive   = true
}

variable "discord_webhook_debug_url" {
  description = "Discord webhook URL for the health check's clean-run reports (aws/scripts/health-check.sh). Findings go to discord_webhook_url; an hourly 'all checks passed' goes here, which also proves the check itself is still running. Leave empty to keep clean runs silent."
  type        = string
  default     = ""
  sensitive   = true
}

variable "mail_username" {
  description = "SMTP username for password reset mails (the Gmail address). Leave empty to disable mail."
  type        = string
  default     = ""
}

variable "mail_password" {
  description = "SMTP password for mail_username. For Gmail this is an app password (16 characters, no spaces), not the account password."
  type        = string
  default     = ""
  sensitive   = true
}

variable "cors_allowed_origins" {
  description = "Backend CORS allowed origins (the public CloudFront URL, e.g. https://xxxxx.cloudfront.net). Leave empty on the very first apply (the CloudFront domain is not known yet), then set it and apply again so instance recreations bootstrap with the correct origin."
  type        = string
  default     = ""
}

variable "origin_verify_secret" {
  description = <<-EOT
    Shared secret CloudFront sends to the origin as the X-Origin-Verify header, which
    nginx checks before serving. The EC2 security group allows the CloudFront managed
    prefix list, i.e. every AWS account's CloudFront, so without this anyone can point
    their own distribution at this EIP and reach the origin directly. Generate with
    `openssl rand -hex 32`.

    Empty (the default) disables the check: CloudFront then sends no header and nginx
    lets everything through, so a missing value degrades the protection rather than
    taking the site down.
  EOT
  type        = string
  default     = ""
  sensitive   = true
}

variable "github_repo" {
  description = "GitHub repo (owner/name) the instance fetches docker-compose.prod.yml and nginx.prod.conf from at boot."
  type        = string
  default     = "tknknk/yucale"
}

# -----------------------------------------------------------------------------
# Database Settings (PostgreSQL in Docker)
# -----------------------------------------------------------------------------

variable "db_name" {
  description = "Database name"
  type        = string
  default     = "yucale"
}

variable "db_username" {
  description = "Database username"
  type        = string
  default     = "yucale_admin"
}

variable "db_password" {
  description = "Database password (set via environment variable TF_VAR_db_password)"
  type        = string
  sensitive   = true
}

# -----------------------------------------------------------------------------
# S3 Settings
# -----------------------------------------------------------------------------

variable "ics_bucket_name" {
  description = "S3 bucket name for ICS files (must be globally unique)"
  type        = string
  default     = ""
}

# -----------------------------------------------------------------------------
# SSH Access (optional)
# -----------------------------------------------------------------------------

variable "allowed_ssh_cidrs" {
  description = "CIDR blocks allowed for SSH access (empty = no SSH access)"
  type        = list(string)
  default     = []
}
