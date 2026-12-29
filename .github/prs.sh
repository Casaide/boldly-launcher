#!/bin/sh
# prs.sh <tag pattern> <folder> <out.json>
# The merged pull requests that changed <folder> since the last tag matching
# <tag pattern>, as [{number, body}]. Prints the last tag (empty if none).
set -e
last=$(git describe --tags --abbrev=0 --match "$1" 2>/dev/null || true)
git log --format=%H ${last:+$last..}HEAD -- "$2" | while read -r sha; do
  gh api "repos/$GITHUB_REPOSITORY/commits/$sha/pulls" \
    --jq '.[] | select(.merged_at != null and .base.ref == "main") | .number'
done | sort -un | while read -r n; do
  gh api "repos/$GITHUB_REPOSITORY/pulls/$n" --jq '{number, body}'
done | jq -s . > "$3"
echo "$last"
