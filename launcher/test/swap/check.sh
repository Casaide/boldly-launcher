#!/bin/sh
# How Boldly reads what agents and people share (Swap.take), on a desktop JVM.
#   PATH=/path/to/kotlinc/bin:$PATH sh boldly/test/swap/check.sh
set -e
here=$(cd "$(dirname "$0")" && pwd)
src="$here/../../app/src/main/java/casa/cassidy/boldly"
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
if [ -n "$JSON_JAR" ]; then cp "$JSON_JAR" "$out/json.jar"; else
  curl -sSfL --retry 2 -o "$out/json.jar" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar ||
    curl -sSfL --retry 4 -o "$out/json.jar" https://maven-central.storage-download.googleapis.com/maven2/org/json/json/20240303/json-20240303.jar
fi
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  $out/json.jar" | sha256sum -c --quiet
kotlinc -nowarn -cp "$out/json.jar" -include-runtime -d "$out/t.jar" "$src/Swap.kt" "$src/Cue.kt" "$src/Syntax.kt" "$src/RoutineText.kt" "$here/Stub.kt" "$here/SwapCheck.kt" 2>&1 | grep -v "^warning" || true
HERE="$here" java -cp "$out/t.jar:$out/json.jar" casa.cassidy.boldly.SwapCheckKt
