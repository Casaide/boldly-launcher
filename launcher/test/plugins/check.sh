#!/bin/sh
# Feed plugins: RSS and Atom read and cut down (Feeds.kt), and the example
# plugins (assets/boldly/plugins/<name>/) read as CUE with https feeds and sites.
#   sh test/plugins/check.sh   (needs kotlinc and a JDK)
set -e
here=$(cd "$(dirname "$0")" && pwd)
app="$here/../../app/src/main"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
if [ -n "$JSON_JAR" ]; then cp "$JSON_JAR" "$out/json.jar"; else
  curl -sSfL --retry 2 -o "$out/json.jar" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar ||
    curl -sSfL --retry 4 -o "$out/json.jar" https://maven-central.storage-download.googleapis.com/maven2/org/json/json/20240303/json-20240303.jar
fi
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  $out/json.jar" | sha256sum -c --quiet
kotlinc -nowarn -cp "$out/json.jar" -include-runtime -d "$out/plugins.jar" "$app/java/casa/cassidy/boldly/Cue.kt" "$app/java/casa/cassidy/boldly/Syntax.kt" "$app/java/casa/cassidy/boldly/Feeds.kt" "$here/PluginsCheck.kt" 2>&1 | grep -v "^warning" || true
java -cp "$out/plugins.jar:$out/json.jar" casa.cassidy.boldly.PluginsCheckKt "$app/assets/boldly/plugins"
