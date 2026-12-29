#!/bin/sh
# Boldly's port of Subroutine's syntax (Syntax.kt) against cases Subroutine
# itself made (cases.json, from gen.go.txt). Needs kotlinc and a JDK.
#   sh boldly/test/syntax/check.sh
set -e
here=$(cd "$(dirname "$0")" && pwd)
app="$here/../../app/src/main"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
[ -z "$JSON_JAR" ] && [ -f /tmp/json-20240303.jar ] && JSON_JAR=/tmp/json-20240303.jar
if [ -n "$JSON_JAR" ]; then cp "$JSON_JAR" "$out/json.jar"; else
  curl -sSfL --retry 2 -o "$out/json.jar" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar ||
    curl -sSfL --retry 4 -o "$out/json.jar" https://maven-central.storage-download.googleapis.com/maven2/org/json/json/20240303/json-20240303.jar
fi
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  $out/json.jar" | sha256sum -c --quiet
[ -f /tmp/json-20240303.jar ] || cp "$out/json.jar" /tmp/json-20240303.jar
kotlinc -nowarn -cp "$out/json.jar" -include-runtime -d "$out/syntax.jar" "$app/java/casa/cassidy/boldly/Syntax.kt" "$here/SyntaxCheck.kt" 2>&1 | grep -v "^warning" || true
java -cp "$out/syntax.jar:$out/json.jar" casa.cassidy.boldly.SyntaxCheckKt "$here/cases.json"
