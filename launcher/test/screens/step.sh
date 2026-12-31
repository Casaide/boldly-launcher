#!/bin/sh
# The mock user's side of mock.py: sends one step and waits for the screen.
#   sh launcher/test/screens/step.sh <clone of the mock/ branch> "<step>"
# Step without its number (step.sh adds it): "press Playground",
# "tap 360 900", "swipe 360 1400 360 300 150", "type torch", "back"...
# Prints mock-session/screen.txt and leaves the picture at
# mock-session/step-N.png (outside git). Waits up to 3 minutes.
set -e
cd "$1"
branch=$(git rev-parse --abbrev-ref HEAD)
git pull -q --rebase origin "$branch"
n=$(( $(sed -n '1s/^step //p' mock-session/screen.txt 2> /dev/null || echo 0) + 1 ))
echo "$n $2" > mock-session/next.txt
git add mock-session/next.txt
git commit -qm "mock: ask step $n"
until git push -q origin "HEAD:$branch" 2> /dev/null; do git pull -q --rebase origin "$branch"; done
for _ in $(seq 90); do
  sleep 2
  git pull -q --rebase origin "$branch" 2> /dev/null || true
  if [ "$(sed -n '1s/^step //p' mock-session/screen.txt)" = "$n" ]; then
    cp mock-session/screen.png "mock-session/step-$n.png"
    cat mock-session/screen.txt
    exit 0
  fi
done
echo "no answer to step $n after 3 minutes"
exit 1
