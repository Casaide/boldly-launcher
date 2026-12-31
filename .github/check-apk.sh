#!/bin/sh
# check-apk.sh <apk> <tag prefix>
# Stops a release that Obtainium couldn't install over the last one: the APK
# must be signed with Boldly's certificate and have a higher versionCode than
# the newest release of the same app.
set -e
BOLDLY_CERT=8dd1c4937a145c102707eced36a4ba9ddb441cf822f3e3a37963e871c12caf98
TOOLS=$ANDROID_HOME/build-tools/36.0.0
cert=$("$TOOLS/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')
[ "$cert" = "$BOLDLY_CERT" ] || { echo "::error::Signed with $cert, not Boldly's certificate"; exit 1; }
code() { "$TOOLS/aapt2" dump badging "$1" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p"; }
new=$(code "$1")
last=$(gh release list --repo "$GITHUB_REPOSITORY" --exclude-drafts --limit 100 --json tagName --jq "[.[] | select(.tagName | startswith(\"$2\"))][0].tagName")
if [ -n "$last" ]; then
  gh release download "$last" --repo "$GITHUB_REPOSITORY" --pattern '*.apk' --dir "$RUNNER_TEMP/last"
  old=$(code "$RUNNER_TEMP"/last/*.apk)
  [ "$new" -gt "$old" ] || { echo "::error::versionCode $new is not above $old ($last)"; exit 1; }
fi
echo "Boldly's certificate, versionCode $new (last: ${old:-none})"
