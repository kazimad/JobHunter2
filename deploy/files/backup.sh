#!/bin/bash
# Copies of the database. Runs in the container "backup".
#   daily    make a copy when the last one is a day old, for ever
#   now      make a copy at once
#   latest   write the newest copy to the output
#   check    is there a fresh copy
set -euo pipefail
umask 077
cd /backups

DAYS=14

make_copy() {
  local name
  name="jobhunter2-$(date -u +%Y-%m-%dT%H%M%SZ).dump"
  # The name appears only when the copy is whole and can be read.
  pg_dump --format=custom --file=unfinished && pg_restore --list unfinished > /dev/null && mv unfinished "$name" || return 1
  # Old copies go only after a new one is ready.
  find . -name 'jobhunter2-*.dump' -mtime "+$((DAYS - 1))" -delete
  echo "A copy is ready: $name, $(stat -c %s "$name") bytes"
}

younger_than() { [ -n "$(find . -name 'jobhunter2-*.dump' -mmin "-$1")" ]; }

case "${1:-}" in
  daily)
    trap 'exit 0' TERM
    while true; do
      younger_than $((24 * 60)) || make_copy || echo "The copy failed, the next try is in 10 minutes"
      sleep 600 &
      wait $!
    done
    ;;
  now) make_copy ;;
  latest) cat "$(find . -name 'jobhunter2-*.dump' | sort | tail -1)" ;;
  check) younger_than $((25 * 60)) ;;
  *) echo "Usage: backup.sh daily|now|latest|check" >&2; exit 2 ;;
esac
