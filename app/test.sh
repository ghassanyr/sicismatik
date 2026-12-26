#!/usr/bin/env bash
# Compiles with Gradle, then runs the tests in a small process of their own.
#   ./test.sh                    every test
#   ./test.sh ScoringTest ...    only these classes
# Set PB_BIN to the pocketbase binary to include the sync tests.
set -euo pipefail
cd "$(dirname "$0")"
if ! ./build.sh -q testClasspath > build/compile.log 2>&1; then
  grep -E '^e:|error:|went wrong|^Only' -A3 build/compile.log | head -60 || echo "The build was stopped, most likely by its memory limit. Try again."
  exit 1
fi

cd app
run() {
  ../limited.sh "${limit:-650}" 120 java -Xmx360m -XX:+UseSerialGC \
    --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED \
    -Drobolectric.pixelCopyRenderMode=hardware -Droborazzi.test.record=true \
    -cp "$(cat build/test.classpath)" org.junit.runner.JUnitCore "${@/#/com.sicmatik.app.}"
}
if [[ $# -gt 0 ]]; then
  limit=750 run "$@"
  exit
fi

# Three at a time. More in one process, or the two that draw next to each other, would need too much memory.
others=($(cd src/test/java/com/sicmatik/app && ls *Test.kt | sed 's/\.kt$//' | grep -vE '^(Screens|Widget|Reminders|Map|Sync)Test$'))
# The screens need about 630 MB.
drawing() { local ok=0; limit=750 run ScreensTest || ok=1; run WidgetTest RemindersTest MapTest || ok=1; return $ok; }
drawing > build/drawing.log 2>&1 & drawing=$!
run SyncTest > build/sync.log 2>&1 & sync=$!
status=0
run "${others[@]}" || status=1
wait $drawing || status=1
wait $sync || status=1
cat build/drawing.log build/sync.log
exit $status
