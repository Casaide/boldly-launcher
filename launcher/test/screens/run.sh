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
adb shell pm grant $app android.permission.POST_NOTIFICATIONS || true
adb shell cmd package set-home-activity $app/.HomeActivity
adb shell settings put secure immersive_mode_confirmations confirmed
# Never sleep or lock while the tests run.
adb shell svc power stayon true
adb shell locksettings set-disabled true 2> /dev/null || true

# First start seeds the folder; the first-run question is marked as asked,
# and the dock holds apps every emulator has.
uid=$(adb shell stat -c %u "/data/data/$app" | tr -d '\r')
adb shell am start -W -n $app/.HomeActivity > /dev/null
sleep 10
adb shell am force-stop $app
adb shell mkdir -p /data/data/$app/shared_prefs
adb shell "echo '<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?><map><boolean name=\"asked\" value=\"true\" /></map>' > /data/data/$app/shared_prefs/boldly-agents.xml"
adb shell chown -R "$uid:$uid" /data/data/$app/shared_prefs
adb shell restorecon -R /data/data/$app/shared_prefs 2> /dev/null || true
adb shell "printf 'apps: [\"com.android.settings\", \"@camera\", \"@phone\", \"@messages\"]\nlabels: true\n' > /sdcard/Android/data/$app/files/boldly/dock.cue"
adb shell am start -W -n $app/.HomeActivity > /dev/null
sleep 6
adb logcat -c -b crash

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
