#!/usr/bin/env bash
# Runs Gradle in upstream/ with the pinned JDK and settings that fit a 16 GB machine.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export JAVA_HOME="${SIDEPHONE_JAVA_HOME:-$ROOT/.toolchain/jdk21}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
cd "$ROOT/upstream"
# If memory runs out, Linux should stop this build and not your other programs.
echo 1000 > /proc/self/oom_score_adj 2>/dev/null || true
exec ./gradlew \
  -Dorg.gradle.java.home="$JAVA_HOME" \
  -Dorg.gradle.jvmargs="-Xmx${SIDEPHONE_HEAP:-3500m} -XX:+UseParallelGC" \
  -Dorg.gradle.parallel=false \
  -Dorg.gradle.workers.max="${SIDEPHONE_WORKERS:-2}" \
  -Pkotlin.compiler.execution.strategy=in-process \
  -PbuildVariants="${SIDEPHONE_VARIANT:-prodWebsiteDebug}" \
  "$@"
