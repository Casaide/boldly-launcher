#!/bin/sh
# Screen recordings of Boldly for the README, on a running emulator. Each
# scene is one MP4 in $1; gif.sh turns them into the README's GIFs.
#
#   sh docs/media/demos.sh demos-out boldly.apk [extra-apks-dir]
# SCENES="5 6" (or a scenes/only file in CI) records just those scenes.
# Run by .github/workflows/demos.yml on a push to demos/<anything>.
# The scene files (home.cue versions, the agent's answer) are in scenes/.
set -x

out=$1
apk=$2
extra=$3
app=casa.cassidy.boldly
here=$(dirname "$0")/scenes
mkdir -p "$out"

for _ in $(seq 10); do adb root > /dev/null 2>&1 && break; sleep 3; done
for _ in $(seq 30); do
  [ "$(adb shell id -u 2> /dev/null | tr -d '\r')" = 0 ] && break
  sleep 1
done
adb install -r "$apk"
if [ -n "$extra" ]; then
  find "$extra" -name '*.apk' | while read -r f; do adb install -r "$f" || true; done
fi
adb shell pm grant $app android.permission.POST_NOTIFICATIONS || true
adb shell cmd package set-home-activity $app/.HomeActivity
adb shell cmd uimode night no
adb shell wm density 420
# Motion on: the GIFs should move the way the phone does.
adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1
keep="casa.cassidy.boldly org.mozilla.firefox com.google.android.dialer com.google.android.apps.messaging com.android.camera2 com.google.android.GoogleCamera com.google.android.contacts com.android.settings com.google.android.documentsui"
for pkg in $(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | tr -d '\r' | grep / | cut -d/ -f1 | sort -u); do
  case " $keep " in *" $pkg "*) ;; *) adb shell pm disable-user --user 0 "$pkg" > /dev/null 2>&1 || true ;; esac
done
adb shell settings put global auto_time 0
# No "Viewing full screen" hint over the player.
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put global sysui_demo_allowed 1
adb shell am broadcast -a com.android.systemui.demo -e command enter > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 0941 > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false > /dev/null
adb shell dumpsys battery set level 100
adb shell dumpsys battery unplug
adb shell date 123009412026.00 > /dev/null

uid=$(adb shell stat -c %u "/data/data/$app" | tr -d '\r')
folder=/sdcard/Android/data/$app/files/boldly

home() {
  adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME -n $app/.HomeActivity > /dev/null
  sleep "${1:-8}"
}

# put <scene file> <path in the Boldly folder>: what an agent or editor does.
put() {
  adb push "$here/$1" /data/local/tmp/put > /dev/null
  adb shell "mkdir -p \$(dirname $folder/$2); cat /data/local/tmp/put > $folder/$2"
}

shot() {
  adb exec-out screencap -p > "$out/$1.png"
}

# The middle of what says <words> (or starts with them), from uiautomator.
at() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
  adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
found = re.findall(r"(?:text|content-desc)=\"([^\"]*)\"[^>]*bounds=\"([^\"]*)\"", sys.stdin.read())
# The exact words first, then anything that starts with them.
for text, box in sorted(found, key=lambda f: f[0] != sys.argv[1]):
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
  sleep "${2:-3}"
}

hold_on() {
  where=$(at "$1")
  [ -n "$where" ] || { echo "nothing says $1"; return 0; }
  adb shell input swipe $where $where 900
  sleep 3
}

ready() {
  for _ in $(seq 30); do
    [ -n "$(at Wednesday)" ] && break
    sleep 2
  done
  sleep 20
}

# Home's apps and routines are drawn by Boldly, so uiautomator can't see
# them: tile <n> taps the nth tile in the row above the dock (1080 x 2400).
tile() {
  adb shell input tap $(( 168 + ($1 - 1) * 242 )) 1832
  sleep "${2:-3}"
}
hold_tile() {
  x=$(( 168 + ($1 - 1) * 242 ))
  adb shell input swipe $x 1832 $x 1832 900
  sleep 3
}

# rec <name> ... stop: one WebM per scene.
# The emulator records on the host at a steady 30 frames a second, so the
# phone's own screenrecord (which only writes when a frame changes, a few a
# second under software rendering) isn't in the way.
rec() {
  recname=$1
  adb emu screenrecord start --fps 30 --bit-rate 12000000 "$(cd "$out" && pwd)/$recname.webm"
  sleep 2
}
stop() {
  sleep 1
  adb emu screenrecord stop
  sleep 3
}

# want <n>: whether to record scene n. SCENES="5 6" records only those.
want() {
  [ -z "$SCENES" ] && return 0
  case " $SCENES " in *" $1 "*) return 0 ;; esac
  return 1
}

# First start seeds the folder; the first-run question is marked as asked.
home 15
adb shell am force-stop $app
adb shell mkdir -p /data/data/$app/shared_prefs
adb shell "echo '<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?><map><boolean name=\"asked\" value=\"true\" /></map>' > /data/data/$app/shared_prefs/boldly-agents.xml"
adb shell chown -R "$uid:$uid" /data/data/$app/shared_prefs
adb shell restorecon -R /data/data/$app/shared_prefs 2> /dev/null || true
adb shell "sed -i 's/^drift: .*/drift: \"gentle\"\nlook: \"light\"\nicons: \"ring\"/' $folder/theme.cue"
adb shell "cp $folder/theme.cue /data/local/tmp/theme-day.cue"
put home-start.cue home.cue
put battery-check.cue routines/battery-check.cue
adb shell "cat > $folder/dock.cue" <<CUE
apps: ["@phone", "org.mozilla.firefox", "@messages", "@camera"]
labels: true
CUE
adb shell rm -rf $folder/apps/scanner
home 4
ready
shot 0-start

if want 0; then
# 0. Waking the phone: the burst, a full home, the page to its left.
adb shell "sed -i 's/^motion: .*/motion: {install: \"burst\", morning: \"gentle\", unlock: \"burst\"}/' $folder/theme.cue"
# A full home: a widget, apps made of files, a routine, a page to the left.
put morning.cue widgets/morning.cue
put focus.cue routines/focus.cue
put trains.cue widgets/trains.cue
put page-left-plain.cue pages/left.cue
put home-edited.cue home.cue
home 10
# screenrecord needs the screen on, so it starts at the lock screen; the
# burst plays when the phone unlocks.
adb shell input keyevent 26
sleep 3
adb shell input keyevent 224
sleep 2
rec 0-wake
adb shell wm dismiss-keyguard
sleep 7
adb shell input swipe 120 1200 975 1200 450
sleep 5
adb shell input swipe 975 1200 120 1200 450
sleep 4
stop
adb shell "sed -i 's/^motion: .*/motion: {install: \"burst\", morning: \"gentle\", unlock: \"none\"}/' $folder/theme.cue"
adb shell "cp $folder/theme.cue /data/local/tmp/theme-day.cue"
home 4
fi

if want 1; then
# 1. Home is a folder of files: save one and home changes, a lot.
put morning.cue widgets/morning.cue
put focus.cue routines/focus.cue
put trains.cue widgets/trains.cue
put page-left-plain.cue pages/left.cue
put home-start.cue home.cue
home 6
rec 1-files
sleep 3
put home-edited.cue home.cue
sleep 8
put theme-night.cue theme.cue
sleep 22
put theme-ember.cue theme.cue
sleep 22
stop
shot 1-files-end
adb shell "cp /data/local/tmp/theme-day.cue $folder/theme.cue"
sleep 12
fi

if want 2; then
# 2. An agent answers with files: Boldly checks them, Try it, Undo.
adb shell "cat /data/local/tmp/theme-day.cue > $folder/theme.cue"
put home-start.cue home.cue
adb shell rm -f $folder/widgets/glance.cue $folder/widgets/work.cue $folder/routines/coin.cue $folder/routines/focus.cue $folder/pages/work.cue
home 6
adb push "$here/answer.md" /data/local/tmp/answer.md > /dev/null
rec 2-agent
sleep 2
adb shell 'am start -a android.intent.action.SEND -t text/plain -n casa.cassidy.boldly/.OpenActivity --es android.intent.extra.TEXT "$(cat /data/local/tmp/answer.md)"' > /dev/null
sleep 5
shot 2-agent-review
press 'Try it' 6
sleep 14
shot 2-agent-home
# The page it added, then Focus.
adb shell input swipe 120 1200 975 1200 450
sleep 5
adb shell input swipe 975 1200 120 1200 450
sleep 3
tile 3 3
press 'Allow' 2
press 'Just this once' 2
sleep 6
stop
shot 2-agent-end
adb shell "cat /data/local/tmp/theme-day.cue > $folder/theme.cue"
sleep 10
fi

if want 3; then
# 3. A routine that starts by itself: plugging in turns the sound down
# and says so. Run once by hand first, to say Always.
put evening.cue routines/evening.cue
put home-when.cue home.cue
home 8
adb shell dumpsys battery unplug
shot 3-when-home
tile 3 4
press 'Always' 3
press 'Allow' 3
adb shell input keyevent 4
home 6
rec 3-when
sleep 3
adb shell dumpsys battery set ac 1
sleep 3
adb shell dumpsys battery set status 2
sleep 12
shot 3-when-note
adb shell cmd statusbar expand-notifications
sleep 6
shot 3-when-shade
adb shell cmd statusbar collapse
sleep 2
stop
adb shell dumpsys battery unplug
adb shell dumpsys battery set level 100
fi

if want 4; then
# 4. An app made of files: Torch by light follows the light sensor.
adb emu sensor set light 120 || true
adb shell am start -W -n $app/.kit.AppActivity --es view torch > /dev/null
sleep 5
press 'Just this once' 3
press 'Allow' 3
rec 4-app
sleep 2
for lux in 110 95 80 66 54 43 34 26 19 13 8 5 3 2 2 2 3 5 9 15 24 36 52 72 95 120 140 160 160; do
  adb emu sensor set light $lux || true
  sleep 0.5
done
stop
shot 4-app-end
adb shell input keyevent 4
sleep 2
fi

if want 5; then
# 5. Loyalty cards in the hold menu: made-up cards, opened from the live
# list that Boldly's own menu.cue keeps there.
for _ in 1 2 3; do adb get-state 2>/dev/null | grep -q device && break; sleep 5; done
adb push "$here/codes.json" /data/local/tmp/codes.json > /dev/null
adb shell "mkdir -p /data/data/$app/files && cp /data/local/tmp/codes.json /data/data/$app/files/codes.json && chown $uid:$uid /data/data/$app/files/codes.json && restorecon /data/data/$app/files/codes.json"
adb shell am force-stop $app
put home-start.cue home.cue
home 10
rec 5-codes
sleep 2
adb shell input swipe 540 900 540 900 900
sleep 3
codes=$(at Codes)
press Codes 3
press 'Allow' 3
# The list's rows are drawn by Boldly: the first card sits just under Codes.
[ -n "$codes" ] && adb shell input tap ${codes% *} $(( ${codes#* } + 93 )) || adb shell input tap 270 846
sleep 3
press 'Just this once' 3
press 'Allow' 3
sleep 4
stop
shot 5-codes-end
adb shell input keyevent 4
sleep 2
adb shell input keyevent 4
sleep 2
fi

if want 6; then
# 6. Films from Jellyfin's public demo server (freely licensed films).
adb shell am start -W -n $app/.MediaLinkActivity > /dev/null
sleep 4
press 'Server address' 1
adb shell input text 'demo.jellyfin.org/stable'
adb shell input keyevent 111
sleep 1
press 'Find it' 10
shot 6-link-found
press 'Use a name and password instead' 3
press 'Name' 1
adb shell input text 'demo'
adb shell input keyevent 111
press 'Sign in' 12
shot 6-linked
press 'Done' 3
adb shell am start -W -n $app/.kit.AppActivity --es view videos > /dev/null
sleep 5
press 'Just this once' 3
press 'Allow' 3
sleep 10
rec 6-videos
sleep 4
shot 6-videos-top
# Films, then Series and one of them, then play what was left half watched.
adb shell input tap 292 1764
sleep 6
shot 6-films
adb shell input swipe 540 1950 540 750 700
sleep 4
adb shell input keyevent 4
sleep 4
adb shell input tap 788 1764
sleep 6
shot 6-series
adb shell input tap 270 630
sleep 6
shot 6-episodes
adb shell input keyevent 4
sleep 3
adb shell input keyevent 4
sleep 4
adb shell input tap 360 576
sleep 14
stop
shot 6-videos-end
fi

# 7. Ask an agent for a plugin: its answer is one folder; turn it on, read
# it, put it on home as a widget.
if want 7; then
curl -s -m 20 https://www.nasa.gov/feeds/iotd-feed/ | head -c 1200; echo
put home-start.cue home.cue
home 6
rec 7-plugin
sleep 2
adb push "$here/answer-plugin.md" /data/local/tmp/answer.md > /dev/null
adb shell 'am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "$(cat /data/local/tmp/answer.md)" -n '$app'/.OpenActivity' > /dev/null
sleep 6
shot 7-1-answer
press 'Try it' 5
shot 7-2-tried
if [ -z "$(at 'Turn on')" ]; then
  adb shell am start -W -n $app/.HomeActivity --es allow boldly.plugin/space > /dev/null
  sleep 5
fi
shot 7-3-turn-on
press 'Turn on' 4
home 3
adb shell input swipe 540 900 540 900 1000
sleep 3
press 'What Boldly can do' 5
press 'Search all' 2
adb shell input text space
sleep 3
adb shell input keyevent 111
sleep 2
press 'Space picture of the day' 3
press 'Allow' 3
sleep 12
shot 7-4-stories
adb shell input swipe 540 1800 540 1050 600
sleep 3
adb shell input swipe 540 1050 540 1800 600
sleep 2
press 'Add to home as' 8
shot 7-5-home
stop
for f in $(adb shell ls $folder/widgets | tr -d '\r'); do echo "== $f"; adb shell cat $folder/widgets/$f; done | head -40
fi

# 8. A page beside home: swipe right for search and widgets.
if want 8; then

put trains.cue widgets/trains.cue
put page-left.cue pages/left.cue
put home-pages.cue home.cue
home 10
rec 8-page
sleep 3
adb shell input swipe 120 1200 975 1200 450
sleep 6
shot 8-1-page
adb shell input swipe 540 1950 540 900 700
sleep 4
shot 8-2-page-down
adb shell input swipe 540 900 540 1950 700
sleep 3
adb shell input swipe 975 1200 120 1200 450
sleep 4
stop
fi

# 9. The Playground: start from an example, see it live, see the same as text.
if want 9; then
put home-start.cue home.cue
home 6
rec 9-playground
adb shell am start -W -a casa.cassidy.boldly.PLAYGROUND -n $app/.HomeActivity > /dev/null
sleep 6
shot 9-1-welcome
# The moving strands can keep uiautomator from reading the screen; these
# fall back to where things sit on 1080 x 2400.
[ -n "$(at 'Tell me when the battery is low')" ] && press 'Tell me when the battery is low' 6 || { adb shell input tap 540 892; sleep 6; }
shot 9-2-example
[ -n "$(at 'Try it')" ] && press 'Try it' 4 || { adb shell input tap 234 2270; sleep 4; }
press 'Allow' 3
press 'Just this once' 3
sleep 4
shot 9-3-tried
adb shell input tap 963 158
sleep 5
shot 9-4-code
adb shell input tap 963 158
sleep 4
stop
fi

# 10. Looks: the same full home on different backgrounds, light and dark.
if want 10; then
adb shell am force-stop $app
home 4
put morning.cue widgets/morning.cue
put focus.cue routines/focus.cue
put trains.cue widgets/trains.cue
put page-left-plain.cue pages/left.cue
put home-edited.cue home.cue
for l in "strands/flight light #1F6CC4" "strands/flight dark #7FB2FF" "strands/warp dark #E0562B" "lines/horizon-sea dark #5BC0EB" "lines/rise-ember dark #FF8A5B" "lines/wave-dusk light #8A5BD6" "lines/fan-sky light #1F6CC4" "lines/horizon-ink dark #C9D4FF"; do
  set -- $l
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
  sleep 22
  shot "10-$(echo $1 | tr / -)-$2"
done
adb shell "cat /data/local/tmp/theme-day.cue > $folder/theme.cue"
fi

if want updatecard; then
# The update card, from the menu's testing chips, light then dark.
adb shell "sed -i 's/^dev: false/dev: true/' $folder/menu.cue"
for l in light dark; do
adb shell "sed -i 's/^look: .*/look: \"$l\"/' $folder/theme.cue"
adb shell am force-stop $app
home 12
adb shell input swipe 360 640 360 640 900
sleep 3
# The testing chips scroll sideways.
adb shell input swipe 950 2052 80 2052 300
sleep 1
adb shell input swipe 950 2052 80 2052 300
sleep 2
press "Update card" 8
shot update-$l
done
fi

echo done
