#!/usr/bin/env bash
# Linux 版 build.ps1：构建/测试独立仿真内核，行为与 PowerShell 脚本一致。
# 用法：./build.sh [build|test|replay|bench|all]
set -euo pipefail

TASK="${1:-test}"
JDK="${JAVA_HOME:-}"
if [[ -z "$JDK" && -x ../tools/jdk/bin/javac ]]; then
    JDK="$(cd ../tools/jdk && pwd)"
fi

cd "$(dirname "$0")"

run() {
    local tool="$1"; shift
    local exe="$tool"
    if [[ -n "$JDK" ]]; then exe="$JDK/bin/$tool"; fi
    "$exe" "$@"
}

OUT="build/tmp-$(date +%s)-$$"
CLASSES="$OUT/core"
CHECKS="$OUT/checks"
FLAGS=(--release 17 -encoding UTF-8 -proc:none -Xlint:all -Werror)
trap 'rm -rf "$OUT"' EXIT

mkdir -p "$CLASSES" build
mapfile -t SOURCES < <(find src/main/java -name '*.java' -type f | sort)
run javac "${FLAGS[@]}" -d "$CLASSES" "${SOURCES[@]}"
run jar --create --file build/principia-core.jar -C "$CLASSES" .

if [[ "$TASK" != "build" ]]; then
    mkdir -p "$CHECKS"
    mapfile -t TESTS < <(find src/test/java -name '*.java' -type f | sort)
    run javac "${FLAGS[@]}" -cp "$CLASSES" -d "$CHECKS" "${TESTS[@]}"
    declare -A RUNS=([test]=Regression [replay]=Replay [bench]=Benchmark)
    for k in "${!RUNS[@]}"; do
        if [[ "$TASK" == "all" || "$TASK" == "$k" ]]; then
            run java -Xms256m -Xmx1g -cp "$CLASSES:$CHECKS" "industry.core.${RUNS[$k]}"
        fi
    done
    if [[ "$TASK" == "test" || "$TASK" == "all" ]]; then
        run java -Xms256m -Xmx1g -cp "$CLASSES:$CHECKS" industry.optics.OpticalRegression
        run java -Xms256m -Xmx1g -cp "$CLASSES:$CHECKS" industry.optics.OpticalAssemblyRegression
    fi
fi
