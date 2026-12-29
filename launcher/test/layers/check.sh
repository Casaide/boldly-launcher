#!/bin/sh
# Who owns a drag when something is open over home. Needs kotlinc and a JDK.
#   sh boldly/test/layers/check.sh
set -e
here=$(cd "$(dirname "$0")" && pwd)
src="$here/../../app/src/main/java/casa/cassidy/boldly"
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
kotlinc -nowarn -include-runtime -d "$out/t.jar" "$src/Layers.kt" "$here/LayersCheck.kt" 2>&1 | grep -v "^warning" || true
java -cp "$out/t.jar" casa.cassidy.boldly.LayersCheckKt
