#!/usr/bin/env bash
# Read-only custom-format PostgreSQL backups. Stop writers first for cross-DB consistency.
set -euo pipefail
if [[ $# -ne 1 || -z "$1" ]]; then
  echo "Usage: $0 OUTPUT_DIRECTORY (quiesce writers before running)" >&2
  exit 2
fi
backup_dir="$1"
mkdir -p -m 700 "$backup_dir"
chmod 700 "$backup_dir"
umask 077
project_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$project_root"
backup_one() {
  local service="$1" database="$2" user="$3" file="$4"
  local temp_file="$backup_dir/$file.tmp" final_file="$backup_dir/$file"
  trap 'rm -f "$temp_file"' RETURN
  docker compose exec -T "$service" pg_dump -U "$user" -d "$database" --format=custom --no-owner > "$temp_file"
  test -s "$temp_file"
  mv "$temp_file" "$final_file"
  trap - RETURN
}
backup_one postgres "${POSTGRES_DB:-paysentinel}" "${POSTGRES_USER:-paysentinel_migrator}" gateway.dump
backup_one provider-db provider_alpha provider_alpha alpha.dump
backup_one beta-db provider_beta provider_beta beta.dump
backup_one gamma-db provider_gamma provider_gamma gamma.dump
(
  cd "$backup_dir"
  shasum -a 256 gateway.dump alpha.dump beta.dump gamma.dump > SHA256SUMS
)
echo "Created four database dumps and checksums in $backup_dir"
echo "Each database is internally consistent; cross-database consistency requires quiescent writers."
