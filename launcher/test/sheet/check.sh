#!/bin/sh
# Where the All apps sheet rests when nothing moves it. Needs kotlinc and a JDK.
#   sh test/sheet/check.sh
set -e
here=$(cd "$(dirname "$0")" && pwd)
src="$here/../../app/src/main/java/casa/cassidy/boldly"
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
kotlinc -nowarn -include-runtime -d "$out/t.jar" "$src/SheetRest.kt" "$here/SheetCheck.kt" 2>&1 | grep -v "^warning" || true
java -cp "$out/t.jar" casa.cassidy.boldly.SheetCheckKt
