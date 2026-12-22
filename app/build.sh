#!/usr/bin/env bash
# Builds inside the limits of limited.sh. Example: ./build.sh assembleRelease
set -euo pipefail
cd "$(dirname "$0")"
exec ./limited.sh 1300 240 ./gradlew --no-daemon --console=plain "$@"
