#!/usr/bin/env bash
set -euo pipefail
project_root="$(cd "$(dirname "$0")/.." && pwd)"
if [[ -n "${JAVA_HOME:-}" ]]; then
  exec "$JAVA_HOME/bin/java" "$@"
fi
for candidate in "$project_root"/.tools/jdk-21*/Contents/Home "$project_root"/.tools/jdk-21*; do
  if [[ -x "$candidate/bin/java" ]]; then
    exec "$candidate/bin/java" "$@"
  fi
done
exec java "$@"
