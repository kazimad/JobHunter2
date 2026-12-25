#!/bin/bash
# Makes a fresh copy of the database on the server and brings it to this computer:
#   deploy/pull-backup.sh ubuntu@ADDRESS
# Copies hold your vacancies, so they are outside of the project folder. The last 14 days are kept.
set -euo pipefail
target=${1:?Usage: deploy/pull-backup.sh ubuntu@ADDRESS}
umask 077
folder="$HOME/JobHunter2-backups"
mkdir -p "$folder"
copy="$folder/jobhunter2-$(date -u +%Y-%m-%dT%H%M%SZ).dump"
trap 'rm -f "$copy.part"' EXIT

ssh "$target" 'cd jobhunter2 && docker compose exec -T backup bash /backup.sh now >&2 && docker compose exec -T backup bash /backup.sh latest' > "$copy.part"
[ "$(head -c 5 "$copy.part")" = PGDMP ] || { echo "The server sent something that is not a copy" >&2; exit 1; }
mv "$copy.part" "$copy"
find "$folder" -name 'jobhunter2-*.dump' -mtime +13 -delete
echo "Saved: $copy"
