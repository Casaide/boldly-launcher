#!/bin/sh
# Boldly never tells Jellyfin a place it hasn't reached. Needs kotlinc and a JDK.
#   sh launcher/test/place/check.sh
set -e
here=$(cd "$(dirname "$0")" && pwd)
src="$here/../../app/src/main/java/casa/cassidy/boldly"
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
kotlinc -nowarn -include-runtime -d "$out/t.jar" "$src/Place.kt" "$here/PlaceCheck.kt" 2>&1 | grep -v "^warning" || true
java -cp "$out/t.jar" casa.cassidy.boldly.PlaceCheckKt
