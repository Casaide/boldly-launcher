#!/bin/sh
# Every shipped file, JSON or CUE, reads the same when Boldly writes it as
# plain CUE (Cue.kt), keeps its comments, and the real cue tool agrees.
# Needs kotlinc and a JDK; the cue tool if $CUE or `cue` is there.
#   sh boldly/test/files/check.sh
set -e
here=$(cd "$(dirname "$0")" && pwd)
app="$here/../../app/src/main"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
[ -z "$JSON_JAR" ] && [ -f /tmp/json-20240303.jar ] && JSON_JAR=/tmp/json-20240303.jar
if [ -n "$JSON_JAR" ]; then cp "$JSON_JAR" "$out/json.jar"; else
  curl -sSfL --retry 4 -o "$out/json.jar" https://maven-central.storage-download.googleapis.com/maven2/org/json/json/20240303/json-20240303.jar
fi
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  $out/json.jar" | sha256sum -c --quiet
src="$app/java/casa/cassidy/boldly"
kotlinc -nowarn -cp "$out/json.jar" -include-runtime -d "$out/t.jar" "$src/Cue.kt" "$src/Syntax.kt" "$here/FilesCheck.kt" 2>&1 | grep -v "^warning" || true
mkdir -p "$out/cue"
java -cp "$out/t.jar:$out/json.jar" casa.cassidy.boldly.FilesCheckKt "$app/assets/boldly" "$out/cue"
cue=${CUE:-$(command -v cue || true)}
if [ -z "$cue" ]; then echo "no cue tool: skipped the check against it"; exit 0; fi
bad=0
for f in $(cd "$out/cue" && find . -name '*.cue' | sort); do
  if ! "$cue" export --out json "$out/cue/$f" > "$out/got.json" 2> "$out/err"; then echo "FAIL cue export $f: $(head -3 "$out/err")"; bad=1; continue; fi
  want="$out/cue/${f%.cue}.want.json"
  [ -f "$want" ] || continue
  python3 -c "import json,sys; a=json.load(open(sys.argv[1])); b=json.load(open(sys.argv[2])); sys.exit(0 if a==b else 1)" "$out/got.json" "$want" || { echo "FAIL cue reads $f differently"; bad=1; }
done
[ $bad = 0 ] && echo "cue tool: every file reads the same"
exit $bad
