#!/bin/sh
# Store screenshots of Boldly Terminal on a running emulator, light and dark:
# where to start, a shell with git, Python, vim, the keys helper and what
# the phone can do. Pictures and the screen's layout
# (uiautomator) land in $1; launcher/tools/frame.py fits them into Play's 9:16.
#
#   sh terminal/tools/screens.sh out terminal.apk [boldly.apk]
# Run by .github/workflows/terminal-screens.yml on a push to terminal-screens/<anything>.
# Both APKs need the same signing key, so Terminal can reach Boldly.
set -e

out=$1
apk=$2
boldly=$3
app=casa.cassidy.boldly.term
mkdir -p "$out"

for _ in $(seq 10); do adb root > /dev/null 2>&1 && break; sleep 3; done
for _ in $(seq 30); do
  [ "$(adb shell id -u 2> /dev/null | tr -d '\r')" = 0 ] && break
  sleep 1
done
[ -z "$boldly" ] || adb install -r "$boldly"
adb install -r "$apk"
adb shell cmd uimode night no
adb shell wm density 420
adb shell settings put global sysui_demo_allowed 1
adb shell am broadcast -a com.android.systemui.demo -e command enter > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 0941 > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false > /dev/null
adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false > /dev/null
# No on-screen keyboard over the pictures: with every keyboard app switched
# off, adb's key events still reach Terminal.
for _ in $(seq 20); do [ -n "$(adb shell ime list -a -s | tr -d '\r')" ] && break; sleep 3; done
for ime in $(adb shell ime list -a -s | tr -d '\r'); do
  adb shell ime disable "$ime" > /dev/null || true
  adb shell pm disable "${ime%%/*}" > /dev/null 2>&1 || true
done

shot() {
  sleep 2
  adb exec-out screencap -p > "$out/$1.png"
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
  adb shell cat /sdcard/ui.xml > "$out/$1.xml" 2> /dev/null || true
  echo "shot $1"
}

# at <words>: the middle of what says that (text or description), or starts with it.
at() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
  adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
for node in re.findall(r"<node [^>]*>", sys.stdin.read()):
    words = re.findall(r" (?:text|content-desc)=\"([^\"]*)\"", node)
    if any(w and w.startswith(sys.argv[1]) for w in words):
        a, b, c, d = map(int, re.findall(r"\d+", re.search(r"bounds=\"([^\"]*)\"", node).group(1)))
        print((a + c) // 2, (b + d) // 2)
        break
' "$1"
}

press() {
  where=$(at "$1")
  [ -n "$where" ] || { echo "nothing says $1"; return 0; }
  adb shell input tap $where
  sleep "${2:-4}"
}

# keys <text>: types it into Terminal a word at a time, at about a person's
# pace (all at once, letters get lost). The device's shell reads each word,
# so it goes inside single quotes; spaces are key presses.
keys() {
  first=1
  printf '%s\n' "$1" | tr ' ' '\n' | while IFS= read -r word; do
    [ -n "$first" ] || adb shell input keyevent 62 < /dev/null
    first=
    [ -z "$word" ] || adb shell "input text '$(printf '%s' "$word" | sed -e "s/'/'\\\\''/g")'" < /dev/null
    sleep 0.3
  done
}

# run <line> [wait]: types it and presses Enter.
run() {
  keys "$1"
  adb shell input keyevent 66
  sleep "${2:-3}"
}

# The keys button sits just right of the Capabilities button.
keys_at() {
  set -- $(at Capabilities)
  [ -z "$1" ] || echo "$(($1 + 121)) $2"
}

# Puts the focus in the shell's typing field (with no keyboard app, Enter
# would otherwise press whatever has focus, such as Back).
focus() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
  where=$(adb shell cat /sdcard/ui.xml | python3 -c '
import re, sys
for box in re.findall(r"class=\"android.widget.EditText\"[^>]*bounds=\"([^\"]*)\"", sys.stdin.read()):
    a, b, c, d = map(int, re.findall(r"\d+", box))
    print((a + c) // 2, (b + d) // 2)
    break
')
  [ -z "$where" ] || adb shell input tap $where
  sleep 1
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
  adb shell cat /sdcard/ui.xml | grep -q 'class="android.widget.EditText"[^>]*focused="true"' \
    && echo "typing field has focus" || echo "typing field has NO focus"
}

start() {
  adb shell am force-stop $app
  adb shell am start -W -n $app/.StartActivity > /dev/null
  sleep 6
}

# The scenes' scripts (tools/screens/) go into Terminal's home as .screens, so
# each picture is one short line to type and shows real output.
scenes() {
  uid=$(adb shell stat -c %u /data/data/$app | tr -d '\r')
  home=/data/data/$app/files/home
  adb push "$(dirname "$0")/screens" /data/local/tmp/screens > /dev/null
  adb shell "rm -rf $home/.screens && cp -r /data/local/tmp/screens $home/.screens && chown -R $uid:$uid $home/.screens"
}

# scene <line> [wait]: a fresh shell that runs one line, typed at a quiet
# prompt (letters typed while a shell starts or finishes get lost).
scene() {
  start
  press "New on this phone" 8
  focus
  run "$1" "${2:-6}"
}

pictures() {
  look=$1
  start
  # A tap on the heading puts Android in touch mode, so no row shows a focus band.
  set -- $(at "Where to?")
  [ -z "$1" ] || adb shell input tap "$1" "$2"
  shot "1-start-$look"
  press "New on this phone" 8
  scenes
  focus
  run "sh .screens/setup.sh" 150
  shot "0-setup-$look"

  scene "sh .screens/git.sh"
  shot "2-git-$look"
  scene "sh .screens/python.sh" 40
  shot "3-python-$look"
  scene "sh .screens/vim.sh"
  shot "4-vim-$look"

  # Hold the keys button: the keys helper follows vim.
  where=$(keys_at)
  if [ -n "$where" ]; then
    adb shell input motionevent DOWN $where
    sleep 2
    adb exec-out screencap -p > "$out/5-keys-$look.png"
    echo "shot 5-keys-$look"
    adb shell input motionevent UP $where
    sleep 2
  fi

  press Capabilities 5
  shot "6-capabilities-$look"
  adb shell input keyevent 4
  sleep 2
}

pictures light
adb shell cmd uimode night yes
sleep 3
pictures dark
adb shell cmd uimode night no
ls -la "$out"
