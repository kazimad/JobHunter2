#!/bin/bash
# Prepares a new Ubuntu server once. Run it in your own terminal, it asks for the key of the Claude API:
#   scp deploy/setup.sh ubuntu@ADDRESS: && ssh -t ubuntu@ADDRESS bash setup.sh
# A second run changes nothing that is already there.
set -euo pipefail

echo "1/3 Docker and automatic security updates"
sudo apt-get update -q
sudo DEBIAN_FRONTEND=noninteractive apt-get install -yq docker.io docker-compose-v2 docker-buildx unattended-upgrades rsync
sudo usermod -aG docker "$USER"
printf '%s\n' \
  'APT::Periodic::Update-Package-Lists "1";' \
  'APT::Periodic::Unattended-Upgrade "1";' \
  'Unattended-Upgrade::Automatic-Reboot "true";' \
  'Unattended-Upgrade::Automatic-Reboot-Time "03:30";' | sudo tee /etc/apt/apt.conf.d/90-jobhunter2 > /dev/null

echo "2/3 Address"
mkdir -p ~/jobhunter2
cd ~/jobhunter2
address=$(curl -fsS https://checkip.amazonaws.com)

echo "3/3 Secrets"
if [ -e .env ]; then
  echo "The file .env is already here, it stays as it is."
else
  key=
  while [[ $key != sk-ant-* ]]; do
    read -rsp "The key of the Claude API (it stays invisible, then press Enter): " key
    echo
  done
  (
    umask 077
    cat > .env <<END
ANTHROPIC_API_KEY=$key
ACCESS_TOKEN=$(openssl rand -hex 32)
DATABASE_PASSWORD=$(openssl rand -hex 32)
DAILY_LIMIT_USD=1
SITE_ADDRESS=$address
END
  )
fi
echo
echo "Ready. The address of the server: https://$(sed -n 's/^SITE_ADDRESS=//p' .env)"
echo "The token for the app is in ~/jobhunter2/.env, in the line ACCESS_TOKEN."
