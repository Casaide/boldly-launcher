#!/bin/sh
# Saved codes on a desktop JVM: what a code says (What.kt), and every kind
# Boldly saves drawn by zxing-cpp and read back (the app's own bridge, built
# for this computer). Needs kotlinc, a JDK, cmake and a C++ compiler.
#   sh launcher/test/codes/check.sh
set -e
here=$(cd "$(dirname "$0")" && pwd)
src="$here/../../app/src/main/java/casa/cassidy/boldly/codes"
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
cmake -S "$here" -B "$out/native" -DCMAKE_BUILD_TYPE=Release > /dev/null
cmake --build "$out/native" -j8 --target boldlycodes > /dev/null 2>&1
lib=$(dirname "$(find "$out/native" -name 'libboldlycodes.so' | head -1)")
kotlinc -nowarn -include-runtime -d "$out/t.jar" "$src/What.kt" "$src/Native.kt" "$here/CodesCheck.kt" 2>&1 | grep -v "^warning" || true
java -Djava.library.path="$lib" -cp "$out/t.jar" casa.cassidy.boldly.codes.CodesCheckKt
