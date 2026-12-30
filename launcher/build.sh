#!/bin/sh
# Builds a signed Boldly APK anywhere with an Android SDK.
# Needs: ANDROID_HOME or local.properties, and BOLDLY_KEYS pointing at a properties
# file with boldly.store, boldly.storePassword, boldly.alias and boldly.keyPassword
# (never committed). Without it the APK is unsigned. Every build gets a higher
# versionCode (minutes since 1970), so each one installs over the last.
# Output: ./out, or BOLDLY_OUT.
set -e
cd "$(dirname "$0")"
KEYS=${BOLDLY_KEYS:-}
if [ -n "$KEYS" ] && [ -f "$KEYS" ] && ! grep -q '^boldly.store=' "$HOME/.gradle/gradle.properties" 2>/dev/null; then
  mkdir -p "$HOME/.gradle" && cat "$KEYS" >> "$HOME/.gradle/gradle.properties"
fi
[ -f local.properties ] || echo "sdk.dir=${ANDROID_HOME:-$HOME/android-sdk}" > local.properties
./gradlew --no-daemon -q assembleRelease -Pboldly.versionCode=$(( $(date +%s) / 60 )) -Pboldly.versionName="${BOLDLY_VERSION:-0.1-$(git rev-parse --short HEAD)}"
OUT=${BOLDLY_OUT:-out}
mkdir -p "$OUT"
APK=$(ls app/build/outputs/apk/release/app-release*.apk | head -1)
cp "$APK" "$OUT/boldly-$(git rev-parse --short HEAD).apk"
echo "$OUT/boldly-$(git rev-parse --short HEAD).apk"
