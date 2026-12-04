#!/usr/bin/env bash
set -euo pipefail

# Provision Oracle Cloud Ubuntu 24.04 VPS for RadioRecorder:
# 1) 1 GB swapfile (safety buffer on 1 GB E2.1.Micro)
# 2) Open TCP 80/443 in OCI host iptables and persist
# 3) Install Caddy + Go toolchain
# 4) Create service user, data dir, and /etc/radiorecorder.env with generated API_TOKEN

if [ ! -f /swapfile ]; then
  fallocate -l 1G /swapfile
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  echo '/swapfile none swap sw 0 0' >> /etc/fstab
fi

# Oracle Ubuntu images default-REJECT ports other than 22 in host iptables.
for port in 80 443; do
  if ! iptables -C INPUT -p tcp --dport "$port" -j ACCEPT 2>/dev/null; then
    iptables -I INPUT 5 -p tcp --dport "$port" -j ACCEPT
  fi
done
DEBIAN_FRONTEND=noninteractive apt-get update -qq
DEBIAN_FRONTEND=noninteractive apt-get install -y -qq iptables-persistent caddy ca-certificates curl tar
netfilter-persistent save

# Install Go 1.23.6 if not present
GO_VER="1.23.6"
if ! /usr/local/go/bin/go version 2>/dev/null | grep -q "go${GO_VER}"; then
  curl -fsSL "https://go.dev/dl/go${GO_VER}.linux-amd64.tar.gz" -o /tmp/go.tgz
  rm -rf /usr/local/go
  tar -C /usr/local -xzf /tmp/go.tgz
  rm -f /tmp/go.tgz
fi

if ! id -u radiorecorder >/dev/null 2>&1; then
  useradd --system --no-create-home --shell /usr/sbin/nologin radiorecorder
fi
mkdir -p /var/lib/radiorecorder/segments
chown -R radiorecorder:radiorecorder /var/lib/radiorecorder

if [ ! -f /etc/radiorecorder.env ]; then
  TOKEN=$(openssl rand -hex 24)
  cat >/etc/radiorecorder.env <<EOF
LISTEN_ADDR=127.0.0.1:8080
DATA_DIR=/var/lib/radiorecorder
RETENTION_DAYS=30
API_TOKEN=${TOKEN}
EOF
  chmod 600 /etc/radiorecorder.env
  chown radiorecorder:radiorecorder /etc/radiorecorder.env
fi

echo "VPS_PROVISION_OK"
