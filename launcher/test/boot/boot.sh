#!/bin/sh
# Measuring only: how long from unlock after a restart until Boldly's home is
# drawn, against the emulator's own launcher, and what the lock screen shows
# before the first unlock.   sh boot.sh boldly.apk out
apk=$1; out=$2; app=casa.cassidy.boldly
mkdir -p "$out"
up() { adb shell cat /proc/uptime | cut -d' ' -f1; }
waitboot() {
  adb wait-for-device
  for _ in $(seq 180); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 1; done
}
pic() { adb exec-out screencap -p > "$out/$1.png"; }
# Unlock with the PIN, then for 10 s note what's on top and grab pictures.
unlock_and_watch() {
  tag=$1
  adb shell input keyevent KEYCODE_WAKEUP; sleep 1
  adb shell wm dismiss-keyguard; sleep 1
  pic "$tag-keyguard"
  t0=$(up); echo "$tag unlock at $t0" | tee -a "$out/times.txt"
  adb shell input text 1234; adb shell input keyevent 66
  for i in $(seq 20); do
    top=$(adb shell dumpsys activity activities | grep -m1 "topResumedActivity" | tr -d '\r')
    echo "$tag $(up) $top" >> "$out/top.txt"
    [ $((i % 2)) = 0 ] && pic "$tag-after-$i"
    sleep 0.4
  done
  adb logcat -d -v monotonic > "$out/$tag-logcat.txt"
  grep -E "BoldlyBoot|Displayed|FallbackHome|FuseDaemon|fuse|MediaProvider|providers.media|WallpaperManagerService|ActivityTaskManager: START.*HOME|Fully drawn|wallpaper|ACTION_USER_UNLOCKED|USER_UNLOCKED" "$out/$tag-logcat.txt" | grep -v "^--------- " > "$out/$tag-key.txt"
  echo "== $tag" ; grep -E "BoldlyBoot|Displayed" "$out/$tag-key.txt" | head -40
}

for _ in $(seq 10); do adb root > /dev/null 2>&1 && break; sleep 3; done
sleep 3
adb install -r "$apk" || exit 1
sh "$(dirname "$0")/../screens/setup.sh"
adb shell svc power stayon false
adb shell locksettings set-disabled false
adb shell locksettings set-pin 1234

# Boldly's moving lines as the phone wallpaper, through Android's own preview.
adb shell am start -a android.service.wallpaper.CHANGE_LIVE_WALLPAPER --ecn android.service.wallpaper.extra.LIVE_WALLPAPER_COMPONENT $app/.StrandsWallpaper
sleep 4
tapText() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb shell cat /sdcard/ui.xml > "$out/ui.xml"
  b=$(python3 - "$1" "$out/ui.xml" <<'PY'
import re,sys
want=sys.argv[1].lower(); x=open(sys.argv[2]).read()
for m in re.finditer(r'<node [^>]*>', x):
    n=m.group(0); t=(re.search(r'text="([^"]*)"',n).group(1)+' '+re.search(r'content-desc="([^"]*)"',n).group(1)).lower()
    if want in t:
        a=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n).group(1)))); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
PY
)
  if [ -n "$b" ]; then adb shell input tap $b; echo "tapped $1 at $b"; else echo "no $1"; return 1; fi
}
pic wallpaper-preview
tapText "set wallpaper" || true; sleep 2; pic wallpaper-dialog
grep -oE 'text="[^"]+"' "$out/ui.xml" | head -30
tapText "lock screen" ; sleep 3
adb shell dumpsys wallpaper | grep -iE "component|mWallpaperComponent|Lock" | head -20 | tee "$out/wallpaper-set.txt"
adb shell input keyevent KEYCODE_HOME

# 1. Restart, unlock as soon as Android says it booted.
for run in boldly-fast boldly-settled; do
  adb reboot; waitboot
  echo "$run boot_completed at $(up)" | tee -a "$out/times.txt"
  adb shell dumpsys wallpaper | grep -iE "mWallpaperComponent|component=" | head -5 > "$out/$run-wallpaper-locked.txt"
  adb shell dumpsys activity activities | grep -m3 -E "topResumedActivity|ResumedActivity" > "$out/$run-top-locked.txt"
  [ $run = boldly-settled ] && sleep 30
  adb shell input keyevent KEYCODE_WAKEUP; sleep 2; pic "$run-locked-screen"
  unlock_and_watch $run
done

echo "== restarts of home after its process is killed (already unlocked)" | tee "$out/cold.txt"
adb shell dumpsys wallpaper | grep -E "mWallpaperComponent" | head -1 | tee -a "$out/cold.txt"
for i in 1 2 3 4 5; do
  adb logcat -c
  adb shell am force-stop $app; sleep 12
  adb logcat -d | grep -E "BoldlyBoot: first draw|Displayed casa" | tr '\n' ' ' | tee -a "$out/cold.txt"; echo | tee -a "$out/cold.txt"
done
adb logcat -d | grep -iE "wallpaper.*(revert|gone|crash|clear)" | head | tee -a "$out/cold.txt"
adb shell dumpsys wallpaper | grep -E "mWallpaperComponent" | head -1 | tee -a "$out/cold.txt"

# 2. The emulator's own launcher, for comparison (Boldly removed).
adb uninstall $app
adb shell pm enable com.android.launcher3 > /dev/null 2>&1; adb shell pm enable com.google.android.apps.nexuslauncher > /dev/null 2>&1
adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tee -a "$out/times.txt"
stock=$(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tr -d '\r ' | grep / | grep -v -e boldly -e settings | head -1)
echo "stock home: $stock" | tee -a "$out/times.txt"
adb shell cmd package set-home-activity "$stock"; adb shell dumpsys activity activities | grep -m1 topResumedActivity
adb reboot; waitboot
echo "stock boot_completed at $(up)" | tee -a "$out/times.txt"
unlock_and_watch stock
