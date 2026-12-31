#!/bin/sh
# Boldly as on its first start, with the first-run question answered and a
# dock of apps every emulator has. run.sh calls it after installing; the mock
# user's `fresh` step calls it after clearing everything Boldly kept.
app=casa.cassidy.boldly
adb shell pm grant $app android.permission.POST_NOTIFICATIONS || true
adb shell cmd package set-home-activity $app/.HomeActivity
adb shell settings put secure immersive_mode_confirmations confirmed
# The emulator's own launcher can put its taskbar over Boldly's dock, and
# Boldly is home here: turn it off. Recent apps in the tests don't use it.
for p in com.android.launcher3 com.google.android.apps.nexuslauncher; do
  adb shell pm disable-user --user 0 $p > /dev/null 2>&1 || true
done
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

