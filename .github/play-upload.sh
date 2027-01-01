#!/bin/sh
# Sends a Play bundle to Play's tracks through the Play Developer API, with
# curl and openssl only.
#
#   sh .github/play-upload.sh boldly-0.9.3.aab 0.9.3 notes.md [package]
#
# The package is Boldly's unless given (Terminal's is casa.cassidy.boldly.term).
# Needs PLAY_SERVICE_ACCOUNT_JSON: the JSON key of a service account that Play
# Console lets release to production and testing tracks for this app (ekho's has both).
# PLAY_TRACKS picks the tracks: internal, alpha (closed testing) and production by default.
set -e
aab=$1
version=$2
notes=$3
pkg=${4:-casa.cassidy.boldly}
api=https://androidpublisher.googleapis.com/androidpublisher/v3/applications/$pkg
umask 077

b64() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }

# A signed JWT for the service account, swapped for an access token.
key="$RUNNER_TEMP/play-key.pem"
printf '%s' "$PLAY_SERVICE_ACCOUNT_JSON" | jq -r .private_key > "$key"
email=$(printf '%s' "$PLAY_SERVICE_ACCOUNT_JSON" | jq -r .client_email)
now=$(date +%s)
head=$(printf '{"alg":"RS256","typ":"JWT"}' | b64)
claims=$(jq -nc --arg iss "$email" --argjson iat "$now" \
  '{iss: $iss, scope: "https://www.googleapis.com/auth/androidpublisher", aud: "https://oauth2.googleapis.com/token", iat: $iat, exp: ($iat + 600)}' | b64)
sig=$(printf '%s.%s' "$head" "$claims" | openssl dgst -sha256 -sign "$key" | b64)
rm -f "$key"
token=$(curl -fsS https://oauth2.googleapis.com/token \
  --data-urlencode grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer \
  --data-urlencode "assertion=$head.$claims.$sig" | jq -r .access_token)
auth="Authorization: Bearer $token"

edit=$(curl -fsS -X POST -H "$auth" -H 'Content-Type: application/json' -d '{}' "$api/edits" | jq -r .id)
code=$(curl -fsS -X POST -H "$auth" -H 'Content-Type: application/octet-stream' --data-binary "@$aab" \
  "https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/$pkg/edits/$edit/bundles?uploadType=media" | jq -r .versionCode)
echo "Uploaded versionCode $code"

# Play allows 500 characters of notes per language.
text=$(head -c 480 "$notes")
for track in ${PLAY_TRACKS:-internal alpha production}; do
  jq -nc --arg track "$track" --arg name "$version" --arg code "$code" --arg text "$text" \
    '{track: $track, releases: [{name: $name, versionCodes: [$code], status: "completed", releaseNotes: [{language: "en-GB", text: $text}]}]}' |
    curl -fsS -X PUT -H "$auth" -H 'Content-Type: application/json' -d @- "$api/edits/$edit/tracks/$track" > /dev/null
  echo "Set $version on $track"
done

# Internal testers get it at once; the closed track goes to Google's review first.
curl -fsS -X POST -H "$auth" "$api/edits/$edit:commit" > /dev/null
echo "Committed: $version on ${PLAY_TRACKS:-internal alpha production}"
