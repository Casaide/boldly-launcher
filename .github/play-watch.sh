#!/bin/sh
# Files Boldly's new Google Play reviews and crash/ANR clusters as GitHub
# issues, once each, with curl, openssl and jq only.
#
#   sh .github/play-watch.sh          # files issues
#   DRY=1 sh .github/play-watch.sh    # only prints what it would file
#
# Needs PLAY_SERVICE_ACCOUNT_JSON (the same service account that uploads) with
# "View app information and download bulk reports" and "Reply to reviews" on
# the app in Play Console, and the Google Play Developer Reporting API turned on
# in its Google Cloud project. GH_TOKEN needs issues: write.
#
# Play's API only gives reviews that have words, from the last seven days, so
# this runs daily. Reviewers' names stay out: the issues are public.
set -e
pkg=${PLAY_PACKAGE:-casa.cassidy.boldly}
repo=${GITHUB_REPOSITORY:-Casaide/boldly-launcher}
umask 077
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

b64() { openssl base64 -A | tr '+/' '-_' | tr -d '='; }

# A signed JWT for the service account, swapped for an access token.
printf '%s' "$PLAY_SERVICE_ACCOUNT_JSON" | jq -r .private_key > "$tmp/key.pem"
email=$(printf '%s' "$PLAY_SERVICE_ACCOUNT_JSON" | jq -r .client_email)
now=$(date +%s)
head=$(printf '{"alg":"RS256","typ":"JWT"}' | b64)
claims=$(jq -nc --arg iss "$email" --argjson iat "$now" \
  '{iss: $iss, scope: "https://www.googleapis.com/auth/androidpublisher https://www.googleapis.com/auth/playdeveloperreporting", aud: "https://oauth2.googleapis.com/token", iat: $iat, exp: ($iat + 600)}' | b64)
sig=$(printf '%s.%s' "$head" "$claims" | openssl dgst -sha256 -sign "$tmp/key.pem" | b64)
rm -f "$tmp/key.pem"
token=$(curl -fsS https://oauth2.googleapis.com/token \
  --data-urlencode grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer \
  --data-urlencode "assertion=$head.$claims.$sig" | jq -r .access_token)
auth="Authorization: Bearer $token"

# Reads one Play answer into a file; on a refusal, says Google's reason and
# leaves the file empty, so the other half still runs.
failed=
get() { # url file what
  if ! curl -sS -o "$2" -w '%{http_code}' -H "$auth" "$1" > "$2.code" || [ "$(cat "$2.code")" != 200 ]; then
    echo "::warning::Couldn't read $3 ($(cat "$2.code" 2>/dev/null)): $(jq -r '.error.message // .' "$2" 2>/dev/null | head -c 300)"
    echo '{}' > "$2"
    failed=1
  fi
}

# What's been filed already: every issue carries a hidden play-watch mark.
seen="$tmp/seen"
page=1
: > "$seen"
while :; do
  n=$(gh api "repos/$repo/issues?state=all&labels=play&per_page=100&page=$page" --jq '.[].body' |
    tee -a "$seen" | wc -l)
  [ "$n" -gt 0 ] || break
  page=$((page + 1))
done

label() { gh api "repos/$repo/labels" -f name="$1" -f color="$2" -f description="$3" > /dev/null 2>&1 || true; }
file() { # mark title body labels...
  mark=$1 title=$2 body=$3
  shift 3
  grep -qF "<!-- play-watch: $mark -->" "$seen" && return 0
  if [ -n "$DRY" ]; then
    printf '\n== %s\n%s\n' "$title" "$body"
    return 0
  fi
  set -- -f title="$title" -f body="$body
<!-- play-watch: $mark -->" -f "labels[]=play" $(for l in "$@"; do printf -- '-f labels[]=%s ' "$l"; done)
  gh api "repos/$repo/issues" "$@" --jq '"Filed #\(.number) \(.title)"'
}
[ -n "$DRY" ] || {
  label play 01875f "From Google Play: a review or a crash"
  label review c5def5 "A review on Google Play"
  label crash b60205 "A crash or ANR Google Play saw"
}

# Reviews. Each review's newest comment is the one that counts; an edited
# review gets a new issue, as its words changed.
get "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/$pkg/reviews?maxResults=100" "$tmp/reviews.json" reviews
jq -c '.reviews // [] | .[] | {id: .reviewId, c: .comments[0].userComment}' "$tmp/reviews.json" |
  while read -r r; do
    id=$(printf '%s' "$r" | jq -r .id)
    at=$(printf '%s' "$r" | jq -r '.c.lastModified.seconds')
    stars=$(printf '%s' "$r" | jq -r '.c.starRating')
    words=$(printf '%s' "$r" | jq -r '.c.text | gsub("^\\s+|\\s+$"; "")')
    short=$(printf '%s' "$words" | tr '\n' ' ' | cut -c1-60)
    body=$(printf '%s' "$r" | jq -r '.c |
      "**\(.starRating) of 5** on Google Play, \(.lastModified.seconds | tonumber | todate | .[0:10])\n\n" +
      (.text | split("\n") | map("> " + .) | join("\n")) + "\n\n" +
      "Version \(.appVersionName // "unknown"), Android \(.androidOsVersion // "?"), \(.deviceMetadata.productName // .device // "unknown device"), language \(.reviewerLanguage // "?").\n\n" +
      "Reply in [Play Console](https://play.google.com/console) under Ratings and reviews. Close this once it is answered or dealt with."')
    tag=review
    [ "$stars" -le 2 ] && tag="review bug"
    # shellcheck disable=SC2086
    file "review $id $at" "Review: $stars★ \"$short\"" "$body" $tag
  done

# Crash and ANR clusters Play has seen in the last 30 days.
get "https://playdeveloperreporting.googleapis.com/v1beta1/apps/$pkg/errorIssues:search?pageSize=50" "$tmp/issues.json" "crashes (Reporting API)"
jq -c '.errorIssues // [] | .[]' "$tmp/issues.json" |
  while read -r e; do
    name=$(printf '%s' "$e" | jq -r .name)
    title=$(printf '%s' "$e" | jq -r '"\(if .type == "APPLICATION_NOT_RESPONDING" then "ANR" else "Crash" end): \(.cause // "unknown") in \(.location // "unknown")" | .[0:120]')
    body=$(printf '%s' "$e" | jq -r '
      "Google Play saw this \(if .type == "APPLICATION_NOT_RESPONDING" then "ANR" else "crash" end) \(.errorReportCount // "?") times, for \(.distinctUsers // "?") people, in the last 30 days.\n\n" +
      "- Cause: `\(.cause // "unknown")`\n- Where: `\(.location // "unknown")`\n" +
      "- First seen in \(.firstAppVersion.versionCode // "?"), last in \(.lastAppVersion.versionCode // "?")\n\n" +
      (if .issueUri then "[Stack traces in Play Console](\(.issueUri))" else "" end)')
    file "error $name" "$title" "$body" crash bug
  done
[ -z "$failed" ] || exit 1
echo "Checked reviews and crashes for $pkg"
