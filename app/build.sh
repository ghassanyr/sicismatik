#!/usr/bin/env bash
# Builds inside the limits of limited.sh. Example: ./build.sh assembleRelease
set -euo pipefail
cd "$(dirname "$0")"
gradle() { ./limited.sh 1400 300 ./gradlew --no-daemon --console=plain "$@"; }
if [[ "$*" == *Release* ]]; then
  # Compiling and shrinking don't fit in memory together, so compile first in a process of its own.
  gradle compileReleaseJavaWithJavac
  # Shrinking needs a bigger heap and Java's slower-starting, faster-running compiler. The other
  # settings keep Java's memory outside the heap small, which is what used to break the limit.
  export MALLOC_ARENA_MAX=2
  gradle "-Dorg.gradle.jvmargs=-Xmx800m -XX:MaxMetaspaceSize=320m -XX:ReservedCodeCacheSize=96m -XX:CICompilerCount=2 -XX:+UseSerialGC" "$@"
else
  gradle "$@"
fi
