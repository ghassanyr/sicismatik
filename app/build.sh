#!/usr/bin/env bash
# Runs Gradle inside a memory limit, so a heavy build is killed instead of the
# live services on this machine. Example: ./build.sh assembleRelease
set -euo pipefail
cd "$(dirname "$0")"
exec systemd-run --user --scope --quiet -p MemoryMax=2300M -- ./gradlew --no-daemon --console=plain "$@"
