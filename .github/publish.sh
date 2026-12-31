#!/bin/sh
# publish.sh <tag> <title> <notes file> <file>...
# gh release create, tried again when GitHub fails part way (it has answered
# HTTP 500 while publishing, leaving a draft): a draft already there gets its
# files again and is published, otherwise the release is created again. Fails unless the release
# ends up published.
set -e
tag=$1 title=$2 notes=$3; shift 3
target=$(git rev-parse HEAD)
for try in 1 2 3 4 5; do
  if gh release view "$tag" --repo "$GITHUB_REPOSITORY" --json isDraft > /dev/null 2>&1; then
    gh release upload "$tag" --repo "$GITHUB_REPOSITORY" --clobber "$@" &&
      gh release edit "$tag" --repo "$GITHUB_REPOSITORY" --draft=false && break
  else
    gh release create "$tag" --repo "$GITHUB_REPOSITORY" --target "$target" --title "$title" --notes-file "$notes" "$@" && break
  fi
  echo "GitHub didn't take it (try $try); again in $((try * 20)) s"
  sleep $((try * 20))
done
[ "$(gh release view "$tag" --repo "$GITHUB_REPOSITORY" --json isDraft --jq .isDraft)" = false ] || { echo "::error::$tag is still not published"; exit 1; }
echo "Published $tag"
