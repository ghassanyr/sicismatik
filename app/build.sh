#!/usr/bin/env bash
# Builds inside the limits of limited.sh. Example: ./build.sh assembleRelease
set -euo pipefail
cd "$(dirname "$0")"
java=()
if [[ "$*" == *Release* ]]; then
  # Shrinking needs a bigger heap and Java's slower-starting, faster-running compiler.
  java=("-Dorg.gradle.jvmargs=-Xmx900m -XX:MaxMetaspaceSize=320m -XX:ReservedCodeCacheSize=96m -XX:+UseSerialGC")
fi
exec ./limited.sh 1400 300 ./gradlew --no-daemon --console=plain "${java[@]}" "$@"
