#!/bin/sh
# Builds Terminal's Play bundle (AAB), signed with the UPLOAD key. Play re-signs
# it with Boldly's own key (the one build.sh signs APKs with), given to Play
# once as the app signing key, so Play copies, sideloaded copies and Boldly all
# keep trusting each other. -Pboldly.play=true leaves out All files access.
# Needs BOLDLY_UPLOAD_KEYS: the upload key's properties file (never committed).
# Builds the Go core, git, vim and packages first unless build.sh already has.
set -e
cd "$(dirname "$0")"
KEYS=${BOLDLY_UPLOAD_KEYS:?set BOLDLY_UPLOAD_KEYS to the upload key properties file}
ABIS=${BOLDLY_ABIS:-arm64-v8a}
[ -f app/src/main/jniLibs/arm64-v8a/libboldlyterm.so ] || BOLDLY_PARTS_ONLY=1 BOLDLY_ABIS="$ABIS" ./build.sh
[ -f local.properties ] || echo "sdk.dir=${ANDROID_HOME:-$HOME/android-sdk}" > local.properties
SHA=$(git rev-parse --short HEAD)
# The upload key overrides any boldly.* signing props in ~/.gradle/gradle.properties.
set -- $(sed -n 's/^\(boldly\.[A-Za-z]*\)=\(.*\)$/-P\1=\2/p' "$KEYS")
./gradlew --no-daemon -q bundleRelease "$@" -Pboldly.play=true -Pboldly.abis="$(echo $ABIS | tr ' ' ,)" \
  -Pboldly.versionCode=$(( $(date +%s) / 60 )) -Pboldly.versionName="${BOLDLY_VERSION:-0.1-$SHA}"
OUT=${BOLDLY_OUT:-out}
mkdir -p "$OUT"
cp app/build/outputs/bundle/release/app-release.aab "$OUT/boldly-terminal-$SHA.aab"
echo "$OUT/boldly-terminal-$SHA.aab"
