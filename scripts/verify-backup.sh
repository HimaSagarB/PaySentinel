#!/usr/bin/env bash
set -euo pipefail
if [[ $# -ne 1 || -z "$1" ]]; then
  echo "Usage: $0 BACKUP_DIRECTORY" >&2
  exit 2
fi
backup_dir="$(cd "$1" && pwd)"
project_root="$(cd "$(dirname "$0")/.." && pwd)"
(
  cd "$backup_dir"
  shasum -a 256 -c SHA256SUMS
)
cd "$project_root"
for file in gateway.dump alpha.dump beta.dump gamma.dump; do
  docker compose exec -T postgres pg_restore --list < "$backup_dir/$file" >/dev/null
done
echo "Checksums and PostgreSQL archive structure verified; a restore drill is still required."
