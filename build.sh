#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
JDK="${JAVA_HOME:-}"
if [[ -z "$JDK" && -x ../tools/jdk/bin/java ]]; then
    JDK="$(cd ../tools/jdk && pwd)"
fi
exec "${JDK:+$JDK/bin/}java" engine/Build.java "${1:-test}"
