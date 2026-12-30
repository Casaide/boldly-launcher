#!/bin/sh
# Where the pages beside home come to rest after a drag. Needs kotlinc and a JDK.
#   sh test/pages/check.sh
set -e
here=$(cd "$(dirname "$0")" && pwd)
src="$here/../../app/src/main/java/casa/cassidy/boldly"
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
kotlinc -nowarn -include-runtime -d "$out/t.jar" "$src/Paging.kt" "$here/PagesCheck.kt" 2>&1 | grep -v "^warning" || true
java -cp "$out/t.jar" casa.cassidy.boldly.PagesCheckKt
