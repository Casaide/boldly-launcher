#!/bin/sh
# Google Play pictures of Boldly on a running emulator, on a tall phone
# screen, light and dark: home, the hold menu, Capabilities, the
# Playground, the page beside home, an app made of files. Pictures and the
# screen's layout (uiautomator) land in $1; frame.py fits them into Play's 9:16.
#
#   sh docs/media/store/store.sh store-out boldly.apk [terminal.apk] [extra-apks-dir]
# Run by .github/workflows/store.yml on a push to store/<anything>.
# The look follows the default people get: ringed icons, moving lines, a
# clock, a folder, four apps with solid logos in the dock, no widgets on home.
set -e

out=$1
apk=$2
term=$3
extra=$4
here=$(dirname "$0")
app=casa.cassidy.boldly
mkdir -p "$out"

for _ in $(seq 10); do adb root > /dev/null 2>&1 && break; sleep 3; done
for _ in $(seq 30); do
  [ "$(adb shell id -u 2> /dev/null | tr -d '\r')" = 0 ] && break
  sleep 1
done
adb install -r "$apk"
# Boldly Terminal (arm64, translated on the emulator) puts Terminal in the hold menu.
[ -z "$term" ] || adb install -r "$term" || true
# Apps whose logos are solid shapes, for the dock (Firefox, ekho).
if [ -n "$extra" ]; then
  find "$extra" -name '*.apk' | while read -r f; do adb install -r "$f" || true; done
fi
adb shell pm grant $app android.permission.POST_NOTIFICATIONS || true
adb shell cmd package set-home-activity $app/.HomeActivity
adb shell cmd uimode night no
# A modern tall phone: the emulator starts at 1080 x 2400 (screens.yml).
adb shell wm density 420
# Only the apps a fresh phone shows; the emulator's extras are switched off.
keep="casa.cassidy.boldly casa.cassidy.boldly.term org.mozilla.firefox $(adb shell pm list packages | tr -d '\r' | sed -n 's/^package://p' | grep -i ekho | tr '\n' ' ') com.google.android.dialer com.google.android.apps.messaging com.android.camera2 com.google.android.GoogleCamera com.google.android.apps.maps com.google.android.contacts com.android.settings com.google.android.apps.nbu.files com.google.android.documentsui"
for pkg in $(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | tr -d '\r' | grep / | cut -d/ -f1 | sort -u); do
  case " $keep " in *" $pkg "*) ;; *) adb shell pm disable-user --user 0 "$pkg" > /dev/null 2>&1 || true ;; esac
done
# The phone's own clock at 9:41, like the status bar.
adb shell settings put global auto_time 0
# No status bar clutter: demo mode, a full battery and 9:41.
adb shell settings put global sysui_demo_allowed 1
adb shell am broadcast -a com.android.systemui.demo -e command enter > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 0941 > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false > /dev/null
# Boldly reads the battery itself: full, not charging.
adb shell dumpsys battery set level 100
adb shell dumpsys battery unplug

uid=$(adb shell stat -c %u "/data/data/$app" | tr -d '\r')
folder=/sdcard/Android/data/$app/files/boldly

home() {
  adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME -n $app/.HomeActivity > /dev/null
  sleep "${1:-8}"
}

shot() {
  adb shell date 123009412026.00 > /dev/null
  sleep 2
  adb exec-out screencap -p > "$out/$1.png"
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
  adb shell cat /sdcard/ui.xml > "$out/$1.xml" 2> /dev/null || true
  echo "shot $1"
}

# below <words>: just under what says that, for the empty space there.
below() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
  adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
for text, box in re.findall(r"(?:text|content-desc)=\"([^\"]*)\"[^>]*bounds=\"([^\"]*)\"", sys.stdin.read()):
    if text and text.startswith(sys.argv[1]):
        a, b, c, d = map(int, re.findall(r"\d+", box))
        print((a + c) // 2, d + 40)
        break
' "$1"
}

# at <words>: the middle of what says that, or starts with it.
at() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
  adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
for text, box in re.findall(r"(?:text|content-desc)=\"([^\"]*)\"[^>]*bounds=\"([^\"]*)\"", sys.stdin.read()):
    if text and text.startswith(sys.argv[1]):
        a, b, c, d = map(int, re.findall(r"\d+", box))
        print((a + c) // 2, (b + d) // 2)
        break
' "$1"
}

press() {
  where=$(at "$1")
  [ -n "$where" ] || { echo "nothing says $1"; return 0; }
  adb shell input tap $where
  sleep 4
}

back() {
  adb shell input keyevent 4
  sleep 3
}

# First start seeds the folder; then the first-run question is marked as
# asked, and home is set the way the pictures want it: apps, no widgets.
home 15
shot first-run
adb shell am force-stop $app
adb shell mkdir -p /data/data/$app/shared_prefs
adb shell "echo '<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?><map><boolean name=\"asked\" value=\"true\" /></map>' > /data/data/$app/shared_prefs/boldly-agents.xml"
adb shell chown -R "$uid:$uid" /data/data/$app/shared_prefs
adb shell restorecon -R /data/data/$app/shared_prefs 2> /dev/null || true
adb shell "sed -i 's/^drift: .*/drift: \"gentle\"\nlook: \"light\"\nicons: \"ring\"/' $folder/theme.cue"
adb shell "cat > $folder/home.cue" <<'CUE'
clock: {show: true, hours: 24}
date: true
catchup: false
pages: {left: ["left"]}
items: [
	{files: "Documents"},
]
CUE
# The page to the left: search and widgets made of files (one is Rings).
adb shell mkdir -p $folder/pages $folder/widgets
adb push "$here/../scenes/trains.cue" /data/local/tmp/trains.cue > /dev/null
adb shell "cat /data/local/tmp/trains.cue > $folder/widgets/trains.cue"
adb shell "cat > $folder/pages/left.cue" <<'CUE'
items: [
	{search: "web"},
	{widget: "today"},
	{widget: "trains", rows: 4},
	{widget: "battery"},
]
CUE
# The dock like Dominic's phone: four apps with solid logos.
ekho=$(adb shell pm list packages | tr -d '\r' | sed -n 's/^package://p' | grep -i ekho | head -1)
adb shell "cat > $folder/dock.cue" <<CUE
apps: ["@camera", "org.mozilla.firefox", "${ekho:-@messages}", "casa.cassidy.boldly.term"]
labels: true
CUE
# No Scanner anywhere in the pictures, All apps included.
adb shell rm -rf $folder/apps/scanner

# Hold the empty space under the date: the hold menu.
# Taps use the screen's own pixels, as uiautomator reports them.
hold() {
  where=$(below Wednesday)
  [ -n "$where" ] || where='540 700'
  adb shell input swipe $where $where 900
  sleep 4
}

# All apps: swipe up from the strip just above the dock.
apps() {
  where=$(at 'All apps')
  if [ -z "$where" ]; then
    where=$(at Camera)
    [ -n "$where" ] || where='540 2250'
    where="${where% *} $((${where#* } - 160))"
  fi
  adb shell input swipe $where ${where% *} 300 300 || true
  sleep 6
}

# look <light|dark>: Boldly's look and the phone's together.
look() {
  adb shell am force-stop $app
  adb shell cmd uimode night $([ "$1" = dark ] && echo yes || echo no)
  adb shell "sed -i 's/^look: .*/look: \"$1\"/' $folder/theme.cue"
  home 4
  ready
}

# Wait until home has drawn its date (the first start after a change can be slow).
ready() {
  for _ in $(seq 30); do
    [ -n "$(at Wednesday)" ] && break
    sleep 2
  done
  # The date is in the layout before the screen has drawn it.
  sleep 25
}

look light
shot 1-light-home
hold
shot 2-light-hold-menu
back
hold
press 'What Boldly can do' 6
# Past the examples that name other companies' sites, to the phone's own.
adb shell input swipe 540 2000 540 750 1200
sleep 3
shot 3-light-capabilities
back
back
playground() {
  # One of the examples, opened in the Playground as if it were yours.
  adb shell am force-stop $app
  adb shell rm -f /data/data/$app/shared_prefs/boldly-playground.xml
  adb push "$here/../../../launcher/app/src/main/assets/boldly/examples/battery-low.cue" /data/local/tmp/b.cue > /dev/null
  adb shell "mkdir -p $folder/routines; cat /data/local/tmp/b.cue > $folder/routines/battery-low.cue"
  home 8
  adb shell am start -W -a casa.cassidy.boldly.PLAYGROUND --es name battery-low -n $app/.HomeActivity > /dev/null
  sleep 8
  press 'Try it'
  press 'Allow'
  press 'Just this once'
  sleep 4
}
playground
shot 4-light-playground
back
back
home 4
# The page beside home: swipe right.
adb shell input swipe 120 1200 980 1200 450
sleep 8
shot 5-light-page
adb shell input swipe 980 1200 120 1200 450
sleep 3

look dark
shot 6-dark-home
adb shell am start -W -n $app/.kit.AppActivity --es view torch > /dev/null
sleep 6
press 'Just this once'
sleep 4
shot 7-dark-torch
back
playground
shot 8-dark-playground
back
back
# Looks: the same home on three of Boldly's own backgrounds, full size.
for l in "lines/fan-sky light #1F6CC4" "lines/wave-dusk light #8A5BD6" "lines/horizon-sea dark #5BC0EB"; do
  set -- $l
  adb shell am force-stop $app
  adb shell cmd uimode night $([ "$2" = dark ] && echo yes || echo no)
  adb shell "cat > $folder/theme.cue" <<CUE
background: "$1"
morning: "$1"
dark: {background: "$1", morning: "$1"}
paper: "#F7F5F0"
ink: "#1A2444"
accent: "$3"
drift: "gentle"
look: "$2"
icons: "ring"
motion: {install: "burst", morning: "gentle", unlock: "none"}
CUE
  home 4
  ready
  shot "look-$(echo $1 | tr / -)-$2"
done
adb logcat -d -b crash | tail -40
echo done
