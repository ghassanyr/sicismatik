#!/usr/bin/env bash
# Builds inside the limits of limited.sh. Example: ./build.sh assembleRelease
set -euo pipefail
cd "$(dirname "$0")"
limit=1250 # compiling peaks at about 1100
gradle() { ./limited.sh $limit 300 ./gradlew --no-daemon --console=plain "$@"; }
if [[ "$*" == *Release* ]]; then
  # Compiling and shrinking don't fit in memory together, so compile first in a process of its own.
  gradle compileReleaseJavaWithJavac
  # Shrinking needs a bigger heap and Java's slower-starting, faster-running compiler. The other
  # settings keep Java's memory outside the heap small, which is what used to break the limit.
  export MALLOC_ARENA_MAX=2
  limit=1400
  gradle "-Dorg.gradle.jvmargs=-Xmx800m -XX:MaxMetaspaceSize=320m -XX:ReservedCodeCacheSize=96m -XX:CICompilerCount=2 -XX:+UseSerialGC" "$@"
  if [[ "$*" == *assembleRelease* ]]; then
    # Gradle needs its own copy to stay where it is.
    out=app/build/outputs/apk/release
    version=$(sed -n 's/.*"versionName": "\(.*\)".*/\1/p' $out/output-metadata.json)
    apk=$(sed -n 's/.*"outputFile": "\(.*\)".*/\1/p' $out/output-metadata.json)
    cp "$out/$apk" "../sicismatik-$version.apk"
    echo "$(realpath "../sicismatik-$version.apk")"
  fi
else
  gradle "$@"
fi
