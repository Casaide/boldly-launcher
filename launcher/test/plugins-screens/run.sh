#!/bin/sh
# Scratch: set up Boldly on the emulator like test/screens/run.sh (PR 104), then plugins.py.
apk=$1
out=$2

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
OUT="$out" timeout 900 python3 "$here/plugins.py"
