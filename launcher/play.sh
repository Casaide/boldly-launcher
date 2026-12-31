#!/bin/sh
# Builds the Play bundle (AAB) for Google Play testing, signed with the UPLOAD
# key. Play re-signs it with Boldly's own key (the one build.sh signs APKs with),
# which we give Play once as the app signing key, so Play copies, sideloaded
# copies and Terminal all keep trusting each other.
# Needs BOLDLY_UPLOAD_KEYS: the upload key's properties file (never committed).
# versionCode = minutes since 1970, same scheme as build.sh, so a Play build
# made after a sideloaded one installs over it.
set -e
cd "$(dirname "$0")"
KEYS=${BOLDLY_UPLOAD_KEYS:?set BOLDLY_UPLOAD_KEYS to the upload key properties file}
[ -f local.properties ] || echo "sdk.dir=${ANDROID_HOME:-$HOME/android-sdk}" > local.properties
SHA=$(git rev-parse --short HEAD)
# The upload key overrides any boldly.* signing props in ~/.gradle/gradle.properties.
set -- $(sed -n 's/^\(boldly\.[A-Za-z]*\)=\(.*\)$/-P\1=\2/p' "$KEYS")
./gradlew --no-daemon -q bundleRelease "$@" -Pboldly.play=true \
  -Pboldly.versionCode=$(( $(date +%s) / 60 )) -Pboldly.versionName="${BOLDLY_VERSION:-0.1-$SHA}"
OUT=${BOLDLY_OUT:-out}
mkdir -p "$OUT"
cp app/build/outputs/bundle/release/app-release.aab "$OUT/boldly-$SHA.aab"
echo "$OUT/boldly-$SHA.aab"
