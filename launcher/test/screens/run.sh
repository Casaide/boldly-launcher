#!/bin/sh
# Boldly's screens used the way people use them, on a running emulator.
#   sh test/screens/run.sh boldly.apk out core            what a pull request runs
#   sh test/screens/run.sh boldly.apk out walk            every screen, every way out
#   sh test/screens/run.sh boldly.apk out setups          old and damaged folders
#   sh test/screens/run.sh boldly.apk out "persona hurried 60 7"
# Several at once run in turn: "core setups". Needs adb, python3 and an
# emulator image that allows `adb root` (google_apis). Exits 1 on any problem;
# out/report.md lists them, each with a picture (out/fail-NN.png).
# Run by .github/workflows/screens.yml.
apk=$1
out=$2
what=$3
app=casa.cassidy.boldly
here=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$out"

for _ in $(seq 10); do adb root > /dev/null 2>&1 && break; sleep 3; done
for _ in $(seq 30); do
  [ "$(adb shell id -u 2> /dev/null | tr -d '\r')" = 0 ] && break
  sleep 1
done
adb install -r "$apk" || exit 1
sh "$here/setup.sh"

status=0
# Each "what" is one call: "persona hurried 60 7" stays together.
echo "$what" | tr ',' '\n' | while read -r one; do
  [ -n "$one" ] || continue
  # shellcheck disable=SC2086
  SCREENS_OUT="$out" python3 "$here/screens.py" $one < /dev/null || echo 1 > "$out/.failed"
done
adb logcat -d -b crash > "$out/crash.txt"
[ -f "$out/.failed" ] && status=1
rm -f "$out/.failed"
exit $status
