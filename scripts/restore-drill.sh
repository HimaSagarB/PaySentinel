#!/usr/bin/env bash
# Restore four archives into a disposable local PostgreSQL container; never touches live volumes.
set -euo pipefail
if [[ $# -ne 1 || -z "$1" ]]; then
  echo "Usage: $0 BACKUP_DIRECTORY" >&2
  exit 2
fi
backup_dir="$(cd "$1" && pwd)"
(
  cd "$backup_dir"
  shasum -a 256 -c SHA256SUMS >/dev/null
)
container="paysentinel-restore-drill-$$"
cleanup() { docker rm -f "$container" >/dev/null 2>&1 || true; }
trap cleanup EXIT
docker run -d --name "$container" --network none -e POSTGRES_PASSWORD=disposable-restore-only postgres:17.7-alpine >/dev/null
for attempt in {1..30}; do
  if docker exec "$container" pg_isready -U postgres >/dev/null 2>&1; then break; fi
  sleep 1
done
docker exec "$container" pg_isready -U postgres >/dev/null
for role in paysentinel_app paysentinel_migrator provider_alpha provider_beta provider_gamma; do
  docker exec "$container" psql -U postgres -X -q -c "CREATE ROLE $role NOLOGIN"
done
for pair in gateway:paysentinel alpha:provider_alpha beta:provider_beta gamma:provider_gamma; do
  file="${pair%%:*}" database="${pair#*:}"
  docker exec "$container" createdb -U postgres "$database"
  docker cp "$backup_dir/$file.dump" "$container:/tmp/$file.dump" >/dev/null
  docker exec "$container" pg_restore -U postgres --no-owner --exit-on-error -d "$database" "/tmp/$file.dump" >/dev/null
  docker exec "$container" psql -U postgres -d "$database" -X -q -t -A -c 'SELECT count(*) FROM information_schema.tables WHERE table_schema = '\''public'\'';' | while read -r tables; do
    test "$tables" -gt 0 || { echo "No restored public tables in $database" >&2; exit 1; }
    echo "$database restored ($tables public tables)"
  done
done
echo "Disposable four-database restore drill passed; cross-database business consistency still requires investigation."
