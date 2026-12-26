#!/bin/bash
# Prepares a new Ubuntu server. Run it in your own terminal: it asks for the key of the Claude API, the client id of Google
# and the people who may sign in:
#   scp deploy/setup.sh ubuntu@ADDRESS: && ssh -t ubuntu@ADDRESS bash setup.sh
# A second run keeps what is already there and asks only for what is missing.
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

echo "3/3 Settings"
umask 077
if [ -e .env ]; then
  echo "The file .env is already here. What it has stays."
else
  key=
  while [[ $key != sk-ant-* ]]; do
    read -rsp "The key of the Claude API (it stays invisible, then press Enter): " key
    echo
  done
  cat > .env <<END
ANTHROPIC_API_KEY=$key
DATABASE_PASSWORD=$(openssl rand -hex 32)
DAILY_LIMIT_USD=1
SITE_ADDRESS=$address
END
fi

# Asks for a setting that .env does not have yet: name, pattern of a good value, question.
ask() {
  if grep -q "^$1=." .env; then return; fi
  value=
  while [[ ! $value =~ $2 ]]; do
    read -rp "$3: " value
    value=${value//[[:space:]]/}
  done
  sed -i "/^$1=/d" .env
  echo "$1=$value" >> .env
}
ask GOOGLE_CLIENT_ID '^[^@]+\.apps\.googleusercontent\.com$' "The client id of the type \"Web application\" in Google Cloud"
ask INVITED_EMAILS '^[^@,]+@[^@,]+(,[^@,]+@[^@,]+)*$' "Who may sign in: addresses of Google accounts, commas between them"
# The personal token from the time before the sign-in. No server takes it any more.
sed -i '/^ACCESS_TOKEN=/d' .env
echo
echo "Ready. The address of the server: https://$(sed -n 's/^SITE_ADDRESS=//p' .env)"
