#!/bin/bash
# Builds the last commit on this computer and starts it on the server:
#   deploy/deploy.sh ubuntu@ADDRESS
# What is not committed does not get there. The database and the secrets on the server stay as they are.
set -euo pipefail
target=${1:?Usage: deploy/deploy.sh ubuntu@ADDRESS}
cd "$(dirname "$0")/.."
revision=$(git rev-parse --short HEAD)

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
mkdir "$work/source"
git archive HEAD | tar -x -C "$work/source"

echo "Build $revision"
(cd "$work/source" && ./gradlew -q :server:installDist)
mv "$work/source/deploy/files" "$work/ready"
mv "$work/source/server/build/install/server" "$work/ready/server"

if ssh "$target" 'test -e jobhunter2/compose.yaml'; then
  "$work/source/deploy/pull-backup.sh" "$target"
fi

echo "Copy to the server"
rsync -rlptz --delete --exclude=.env "$work/ready/" "$target:jobhunter2/"

# Everything starts anew: a running container does not see a changed Caddyfile or backup.sh.
echo "Start"
ssh "$target" 'cd jobhunter2 && docker compose up -d --build --force-recreate --wait --remove-orphans && docker image prune -f > /dev/null'

address=$(ssh "$target" "sed -n 's/^SITE_ADDRESS=//p' jobhunter2/.env")
# The first certificate takes some seconds.
curl -fsS --retry 12 --retry-delay 5 --retry-all-errors "https://$address/health"
echo
echo "Version $revision works at https://$address"
