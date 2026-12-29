#!/bin/sh
# Boldly's Nostr code (app/src/main/java/casa/cassidy/boldly/link) on a
# desktop JVM. Needs a JDK, and node with nostr-tools 2.26.1 findable
# (NODE_PATH), which only this check uses: Boldly itself has no libraries.
#   NODE_PATH=/path/to/node_modules sh boldly/test/link/check.sh
set -e
here=$(cd "$(dirname "$0")" && pwd)
src="$here/../../app/src/main/java/casa/cassidy/boldly/link"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
# org.json, which Android has built in: JSON_JAR if given, else from Maven
# Central or Google's mirror of it.
if [ -n "$JSON_JAR" ]; then
  cp "$JSON_JAR" "$out/json.jar"
else
  curl -sSfL --retry 2 -o "$out/json.jar" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar ||
    curl -sSfL --retry 4 -o "$out/json.jar" https://maven-central.storage-download.googleapis.com/maven2/org/json/json/20240303/json-20240303.jar
fi
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  $out/json.jar" | sha256sum -c --quiet
echo "34c9d1d9c3a88d524bc80778540dc43f8306ec249a7485293063c376db851c2d  $here/bip340.vectors.csv" | sha256sum -c --quiet
node "$here/wraps.cjs" > "$out/theirs.json"
javac -d "$out/classes" -cp "$out/json.jar" "$src/Nip44.java" "$src/Schnorr.java" "$src/Hex.java" "$src/Event.java" "$src/Gift.java" "$here/Check.java"
java -cp "$out/classes:$out/json.jar" casa.cassidy.boldly.link.Check \
  "$here/nip44.vectors.json" "$here/bip340.vectors.csv" "$out/theirs.json" "$out/ours.json"
node "$here/wraps.cjs" "$out/ours.json" > "$out/opened.json"
node -e '
const o = require(process.argv[1]); const ours = require(process.argv[2])
const ok = o.length === 2 && o.every((x) => !x.error && x.sameAuthor && x.from === ours.from) &&
  o[0].kind === 14 && o[0].content === "status.json: home.json used 👍 \"ok\"\n/done" && o[1].kind === 30078
console.log(ok ? "nostr-tools opened ours" : "FAILED nostr-tools: " + JSON.stringify(o)); process.exit(ok ? 0 : 1)' "$out/opened.json" "$out/ours.json"

# The link end to end: a test relay, the machine played by nostr-tools, and
# Boldly's Courier + Relay (Kotlin, compiled with kotlinc).
SRC="$src" OUT="$out" HERE="$here" sh "$here/link.sh"
