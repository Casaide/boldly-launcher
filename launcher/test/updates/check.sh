#!/bin/sh
# Which Boldly update is out and what its card says (UpdateRules.kt). Needs kotlinc and a JDK.
#   sh launcher/test/updates/check.sh
set -e
here=$(cd "$(dirname "$0")" && pwd)
app="$here/../../app/src/main"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
if [ -n "$JSON_JAR" ]; then cp "$JSON_JAR" "$out/json.jar"; else
  curl -sSfL --retry 2 -o "$out/json.jar" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar ||
    curl -sSfL --retry 4 -o "$out/json.jar" https://maven-central.storage-download.googleapis.com/maven2/org/json/json/20240303/json-20240303.jar
fi
kotlinc -nowarn -cp "$out/json.jar" -include-runtime -d "$out/updates.jar" "$app/java/casa/cassidy/boldly/UpdateRules.kt" "$here/UpdatesCheck.kt" 2>&1 | grep -v "^warning" || true
java -cp "$out/updates.jar:$out/json.jar" casa.cassidy.boldly.UpdatesCheckKt
