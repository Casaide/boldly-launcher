#!/bin/bash
# next-version.sh <tag prefix> <folder> <first version>
# The version after the last published release: a breaking change or feat under
# <folder> bumps the minor, anything else the patch. A tag already taken (by a
# release GitHub failed to publish) is stepped past, never reused or deleted.
set -e
last=$(sh "$(dirname "$0")/last-release.sh" "$1") || { echo "::error::Couldn't read the releases" >&2; exit 1; }
if [ -z "$last" ]; then next=$3; else
  log=$(git log --format='%s%n%b' "$last..HEAD" -- "$2")
  IFS=. read -r major minor patch <<< "${last#"$1"}"
  if printf '%s\n' "$log" | grep -qE '^[a-z]+(\(.+\))?!:|^BREAKING CHANGE|^feat(\(.+\))?:'; then
    minor=$((minor + 1)); patch=0
  else patch=$((patch + 1)); fi
  next="$major.$minor.$patch"
fi
while git rev-parse -q --verify "refs/tags/$1$next" > /dev/null; do
  IFS=. read -r major minor patch <<< "$next"; next="$major.$minor.$((patch + 1))"
done
echo "$next"
