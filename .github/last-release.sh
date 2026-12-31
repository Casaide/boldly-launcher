#!/bin/sh
# last-release.sh <tag prefix>
# The newest x.y.z tag with that prefix whose release is published. A tag left
# behind by a release GitHub failed to publish (a draft, or no release at all)
# doesn't count, so the next run ships its changes again instead of skipping them.
# If GitHub can't be asked, this fails rather than answer "none".
set -e
tags=$(gh api "repos/$GITHUB_REPOSITORY/releases?per_page=100" --jq '.[] | select(.draft | not) | .tag_name')
printf '%s\n' "$tags" | grep -E "^$1[0-9]+\.[0-9]+\.[0-9]+\$" | sort -V | tail -1
