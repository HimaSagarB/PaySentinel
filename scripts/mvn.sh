#!/usr/bin/env bash
set -euo pipefail
project_root="$(cd "$(dirname "$0")/.." && pwd)"
if [[ -z "${JAVA_HOME:-}" ]]; then
  for candidate in "$project_root"/.tools/jdk-21*/Contents/Home "$project_root"/.tools/jdk-21*; do
    if [[ -x "$candidate/bin/java" ]]; then export JAVA_HOME="$candidate"; break; fi
  done
fi
export MAVEN_USER_HOME="${MAVEN_USER_HOME:-$project_root/.tools/maven-user}"
exec "$project_root/backend/mvnw" -Dmaven.repo.local="$project_root/.tools/m2" -f "$project_root/backend/pom.xml" "$@"
