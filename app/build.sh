#!/usr/bin/env bash
# Runs Gradle inside a memory limit, so a heavy build is killed instead of the
# live services on this machine. The Gradle process stays warm for 5 minutes. Example: ./build.sh assembleRelease
set -euo pipefail
cd "$(dirname "$0")"
exec systemd-run --user --scope --quiet -p MemoryMax=1900M -- choom -n 1000 -- ./gradlew --console=plain "$@"
