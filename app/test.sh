#!/usr/bin/env bash
# Compiles with Gradle, then runs the tests in a small process of their own.
#   ./test.sh                    every test
#   ./test.sh ScoringTest ...    only these classes
# Set PB_BIN to the pocketbase binary to include the sync tests.
set -euo pipefail
cd "$(dirname "$0")"
if ! ./build.sh -q testClasspath > build/compile.log 2>&1; then
  grep -E '^e:|error:|went wrong' -A3 build/compile.log | head -60
  exit 1
fi
./gradlew --stop > /dev/null

names=("$@")
[[ $# -gt 0 ]] || names=($(cd app/src/test/java/com/sicmatik/app && ls *Test.kt | sed 's/\.kt$//'))
cd app
exec systemd-run --user --scope --quiet -p MemoryMax=1300M -- choom -n 1000 -- \
  java -Xmx640m -XX:+UseSerialGC \
  --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED \
  -Drobolectric.pixelCopyRenderMode=hardware -Droborazzi.test.record=true \
  -cp "$(cat build/test.classpath)" org.junit.runner.JUnitCore "${names[@]/#/com.sicmatik.app.}"
