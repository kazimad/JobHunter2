#!/bin/bash
# Builds the report about quality, product and operation (spec 007) and opens it. It is free: no LLM is asked.
#   deploy/metrics.sh ubuntu@ADDRESS   the numbers of the server
#   deploy/metrics.sh                  the numbers of the database on this computer
set -euo pipefail
cd "$(dirname "$0")/.."
numbers=$(mktemp)
trap 'rm -f "$numbers"' EXIT

if [ $# -gt 0 ]; then
  origin=server
  ssh "$1" 'cd jobhunter2 && docker compose exec -T server /app/bin/server metrics' > "$numbers"
else
  origin=local
  ./gradlew --quiet --console=plain :server:run --args=metrics > "$numbers"
fi
./gradlew --quiet --console=plain :evals:metrics --args="$numbers $origin"

# On a Mac. Elsewhere the path of the page is in the last line.
if command -v open > /dev/null; then open build/metrics.html; fi
