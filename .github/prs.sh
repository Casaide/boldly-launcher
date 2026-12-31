#!/bin/sh
# prs.sh <tag prefix> <folder> <out.json>
# The merged pull requests that changed <folder> since the last published
# release with that prefix, as [{number, body}]. Prints its tag (empty if none).
set -e
last=$(sh "$(dirname "$0")/last-release.sh" "$1") || { echo "::error::Couldn't read the releases" >&2; exit 1; }
git log --format=%H ${last:+$last..}HEAD -- "$2" | while read -r sha; do
  gh api "repos/$GITHUB_REPOSITORY/commits/$sha/pulls" \
    --jq '.[] | select(.merged_at != null and .base.ref == "main") | .number'
done | sort -un | while read -r n; do
  gh api "repos/$GITHUB_REPOSITORY/pulls/$n" --jq '{number, body}'
done | jq -s . > "$3"
echo "$last"
