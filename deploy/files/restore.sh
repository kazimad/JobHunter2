#!/bin/bash
# Puts a copy of the database back. Run it on the server, in the folder jobhunter2:
#   ./restore.sh < copy.dump
# Everything that the database has now is replaced. Before that the script makes one more copy.
set -euo pipefail
cd "$(dirname "$0")"

copy=$(mktemp)
trap 'rm -f "$copy"' EXIT
cat > "$copy"

in_db() { docker compose exec -T db "$@"; }

in_db pg_restore --list < "$copy" > /dev/null || { echo "This is not a copy of the database. Nothing changed." >&2; exit 1; }
docker compose exec -T backup bash /backup.sh now
# Whatever happens next, the server must run again.
trap 'rm -f "$copy"; docker compose up -d --wait' EXIT
docker compose stop server
in_db dropdb -U jobhunter2 --if-exists restored
in_db createdb -U jobhunter2 restored
# The old database stays in place until the new one is complete.
in_db pg_restore -U jobhunter2 --dbname=restored --single-transaction --exit-on-error < "$copy"
in_db psql -U jobhunter2 -d postgres -q -v ON_ERROR_STOP=1 \
  -c "select pg_terminate_backend(pid) from pg_stat_activity where datname = 'jobhunter2'" \
  -c "drop database jobhunter2" -c "alter database restored rename to jobhunter2" > /dev/null
echo "The copy is in place."
