#!/bin/sh
# Routines that start by themselves (When.kt): words, the next time.at, the
# safety stop, on a desktop JVM. Needs kotlinc and a JDK.
#   sh launcher/test/when/check.sh
set -e
here=$(cd "$(dirname "$0")" && pwd)
src="$here/../../app/src/main/java/casa/cassidy/boldly"
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
[ -z "$JSON_JAR" ] && [ -f /tmp/json-20240303.jar ] && JSON_JAR=/tmp/json-20240303.jar
if [ -n "$JSON_JAR" ]; then cp "$JSON_JAR" "$out/json.jar"; else
  curl -sSfL --retry 2 -o "$out/json.jar" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar ||
    curl -sSfL --retry 4 -o "$out/json.jar" https://maven-central.storage-download.googleapis.com/maven2/org/json/json/20240303/json-20240303.jar
fi
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  $out/json.jar" | sha256sum -c --quiet
kotlinc -nowarn -cp "$out/json.jar" -include-runtime -d "$out/t.jar" "$src/When.kt" "$here/WhenCheck.kt" 2>&1 | grep -v "^warning" || true
java -cp "$out/t.jar:$out/json.jar" casa.cassidy.boldly.WhenCheckKt
