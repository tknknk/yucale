#!/bin/bash
set -e

# =============================================================================
# EC2 User Data Script
# Yucale Service - Docker Compose Setup
#
# This bootstraps a fresh instance into a working deployment:
#   - installs Docker / docker-compose / SSM / CloudWatch agents
#   - fetches the production docker-compose.prod.yml and nginx.prod.conf from
#     the repo (single source of truth) into /opt/yucale
#   - writes /opt/yucale/.env (including CORS_ALLOWED_ORIGINS)
#   - starts everything via the yucale systemd service
# =============================================================================

# -----------------------------------------------------------------------------
# Variables (injected by Terraform)
# -----------------------------------------------------------------------------
AWS_REGION="${aws_region}"
LOG_GROUP_NAME="${log_group_name}"
S3_BUCKET_NAME="${s3_bucket_name}"
DB_NAME="${db_name}"
DB_USERNAME="${db_username}"
DB_PASSWORD="${db_password}"
ADMIN_EMAIL="${admin_email}"
DISCORD_WEBHOOK_URL="${discord_webhook_url}"
DISCORD_WEBHOOK_DEBUG_URL="${discord_webhook_debug_url}"
MAIL_USERNAME="${mail_username}"
MAIL_PASSWORD="${mail_password}"
CORS_ALLOWED_ORIGINS="${cors_allowed_origins}"
GITHUB_REPO="${github_repo}"
ORIGIN_VERIFY_SECRET="${origin_verify_secret}"

# Public site URL for links in notifications (e.g. the Discord "Review" link).
# Reuse the first CORS origin (the public CloudFront URL) so links resolve to
# the live site instead of localhost.
FRONTEND_URL="$${CORS_ALLOWED_ORIGINS%%,*}"

# -----------------------------------------------------------------------------
# System Setup
# -----------------------------------------------------------------------------

# Swap: the instance has no swap by default. Without it the backend JVM +
# Postgres + agents can push a small box into memory-reclaim thrashing (kswapd0
# burning CPU), making everything slow. A 2GB swapfile gives the kernel
# headroom. Low swappiness keeps it as a safety margin, not a default.
#
# 2026-09-26: rewritten after /swapfile was found on the running instance
# present but inactive, with no fstab entry and swappiness back at the default
# 60 -- the box had been running for months with none of this in effect, while
# the comment above claimed otherwise. Three separate faults:
#
#   - `swapon` ran under `set -e` with nothing catching it, so a failure here
#     aborted the whole bootstrap before Docker was installed. A memory
#     optimisation must never be able to break the boot; hence the `|| echo`
#     on the call below.
#   - the `|| dd` fallback guarded `fallocate`, but fallocate is not what
#     fails -- it succeeds and leaves a file with unwritten extents, which
#     swapon then rejects on XFS (the AL2023 root filesystem). Using dd from
#     the start removes the failure mode instead of trying to catch it.
#   - the fstab line and the swappiness drop-in were written whether or not
#     swapon had worked, and the whole block was skipped whenever /swapfile
#     already existed. So a file that was never activated could never be
#     repaired, and no boot after the first would bring swap back.
#
# The order is now create -> activate -> verify -> persist, and the guard is
# "is swap active" rather than "does the file exist", so a half-finished state
# heals on the next run instead of being skipped.
setup_swap() {
  if swapon --show=NAME --noheadings | grep -q .; then
    echo "swap: already active, nothing to do"
    return 0
  fi

  if [ ! -f /swapfile ]; then
    dd if=/dev/zero of=/swapfile bs=1M count=2048 status=none || return 1
  fi
  chmod 600 /swapfile
  mkswap /swapfile >/dev/null || return 1
  swapon /swapfile || return 1

  # Verify rather than assume: this is precisely the step that silently did
  # not happen, and every line below it is worthless if swap is not really on.
  if ! swapon --show=NAME --noheadings | grep -q '^/swapfile$'; then
    echo "swap: swapon returned success but /swapfile is not active" >&2
    return 1
  fi

  # Persist only now that it is known to work. Idempotent so a re-run cannot
  # stack duplicate fstab entries.
  grep -q '^/swapfile ' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
  echo 'vm.swappiness=10' > /etc/sysctl.d/99-swappiness.conf
  sysctl -w vm.swappiness=10
  echo "swap: /swapfile active, swappiness 10, persisted to /etc/fstab"
}

# Never fatal. Running without swap costs headroom; losing the bootstrap costs
# the instance.
setup_swap || echo "swap: setup failed, continuing without swap" >&2

# Remove the ECS container agent if present. ECS-optimized AMIs ship it
# running, but this instance is managed via docker-compose (not ECS); the
# idle agent wastes memory/CPU/IO trying to reach a cluster that isn't there.
dnf remove -y ecs-init || true

dnf update -y

# SSM Agent (Session Manager access)
dnf install -y amazon-ssm-agent
systemctl enable amazon-ssm-agent
systemctl start amazon-ssm-agent

# Docker
dnf install -y docker
systemctl enable docker
systemctl start docker

# Docker Compose v2 (standalone binary, ARM64)
DOCKER_COMPOSE_VERSION="v2.24.0"
curl -fL --retry 5 --retry-delay 5 \
  "https://github.com/docker/compose/releases/download/$${DOCKER_COMPOSE_VERSION}/docker-compose-linux-aarch64" \
  -o /usr/local/bin/docker-compose
chmod +x /usr/local/bin/docker-compose

# CloudWatch agent
dnf install -y amazon-cloudwatch-agent

# Allow ec2-user to run docker
usermod -aG docker ec2-user

# Allow the SSM Session Manager user (ssm-user) to run docker without sudo.
# SSM connects as ssm-user (not ec2-user) and creates that account lazily on the
# first session, reusing it if it already exists. Pre-create it here, add it to
# the docker group, and keep the passwordless-sudo entry SSM normally writes.
id ssm-user >/dev/null 2>&1 || useradd -m ssm-user
usermod -aG docker ssm-user
echo 'ssm-user ALL=(ALL) NOPASSWD:ALL' > /etc/sudoers.d/ssm-agent-users
chmod 440 /etc/sudoers.d/ssm-agent-users

# -----------------------------------------------------------------------------
# Application Setup (single source of truth: the GitHub repo)
# -----------------------------------------------------------------------------

APP_DIR="/opt/yucale"
mkdir -p "$APP_DIR"
cd "$APP_DIR"

RAW_BASE="https://raw.githubusercontent.com/$GITHUB_REPO/master"
curl -fL --retry 5 --retry-delay 5 -o docker-compose.yml "$RAW_BASE/docker-compose.prod.yml"
curl -fL --retry 5 --retry-delay 5 -o nginx.prod.conf.template "$RAW_BASE/nginx.prod.conf.template"

# -----------------------------------------------------------------------------
# Environment file (sensitive / per-deployment values consumed by the compose)
# -----------------------------------------------------------------------------

cat > .env << ENV_EOF
DB_NAME=$DB_NAME
DB_USERNAME=$DB_USERNAME
DB_PASSWORD=$DB_PASSWORD
ADMIN_EMAIL=$ADMIN_EMAIL
DISCORD_WEBHOOK_URL=$DISCORD_WEBHOOK_URL
DISCORD_WEBHOOK_DEBUG_URL=$DISCORD_WEBHOOK_DEBUG_URL
MAIL_USERNAME=$MAIL_USERNAME
MAIL_PASSWORD=$MAIL_PASSWORD
CORS_ALLOWED_ORIGINS=$CORS_ALLOWED_ORIGINS
FRONTEND_URL=$FRONTEND_URL
ORIGIN_VERIFY_SECRET=$ORIGIN_VERIFY_SECRET
AWS_REGION=$AWS_REGION
S3_BUCKET_NAME=$S3_BUCKET_NAME
TZ=Asia/Tokyo
ENV_EOF
chmod 600 .env

# -----------------------------------------------------------------------------
# systemd service (pulls latest images, then starts the stack)
# -----------------------------------------------------------------------------

cat > /etc/systemd/system/yucale.service << 'SERVICE_EOF'
[Unit]
Description=Yucale Application
After=docker.service
Requires=docker.service

[Service]
Type=oneshot
RemainAfterExit=yes
WorkingDirectory=/opt/yucale
ExecStartPre=-/usr/local/bin/docker-compose pull
ExecStart=/usr/local/bin/docker-compose up -d
ExecStop=/usr/local/bin/docker-compose down
TimeoutStartSec=600

[Install]
WantedBy=multi-user.target
SERVICE_EOF

systemctl daemon-reload
systemctl enable yucale
systemctl start yucale || true

# -----------------------------------------------------------------------------
# CloudWatch Agent Configuration
# -----------------------------------------------------------------------------

cat > /opt/aws/amazon-cloudwatch-agent/etc/amazon-cloudwatch-agent.json << CWAGENT_EOF
{
  "agent": {
    "metrics_collection_interval": 60,
    "run_as_user": "root"
  },
  "logs": {
    "logs_collected": {
      "files": {
        "collect_list": [
          {
            "file_path": "/var/log/messages",
            "log_group_name": "$LOG_GROUP_NAME",
            "log_stream_name": "{instance_id}/messages",
            "retention_in_days": 7
          },
          {
            "file_path": "/var/log/user-data.log",
            "log_group_name": "$LOG_GROUP_NAME",
            "log_stream_name": "{instance_id}/user-data",
            "retention_in_days": 7
          }
        ]
      }
    }
  },
  "metrics": {
    "namespace": "Yucale",
    "metrics_collected": {
      "mem": {
        "measurement": ["mem_used_percent"]
      },
      "disk": {
        "measurement": ["disk_used_percent"],
        "resources": ["/"]
      }
    }
  }
}
CWAGENT_EOF

systemctl enable amazon-cloudwatch-agent
systemctl start amazon-cloudwatch-agent

# -----------------------------------------------------------------------------
# Done
# -----------------------------------------------------------------------------

echo "$(date): EC2 user data script completed" >> /var/log/user-data.log
