#!/usr/bin/env python3
# Plugins on an emulator, the way a person uses them (scratch check for PR 107):
# BBC turned on, run, turned off; Asana's sign-in page opening; a plugin sent
# by an agent shown before it's added. Pictures of every step in OUT.
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET
_run = subprocess.run
def _timed(*a, **k):
    k.setdefault("timeout", 60)
    try:
        return _run(*a, **k)
    except subprocess.TimeoutExpired:
        print("     (timed out: %s)" % str(a[0])[:80], flush=True)
        return subprocess.CompletedProcess(a[0], 1, b"" if not k.get("text") else "", b"" if not k.get("text") else "")
subprocess.run = _timed

OUT = os.environ.get("OUT", "plugins-out")
APP = "casa.cassidy.boldly"
os.makedirs(OUT, exist_ok=True)
n = [0]
problems = []
log = open(os.path.join(OUT, "report.md"), "w")


def sh(*a, check=False):
    try:
        return subprocess.run(["adb", "shell", *a], capture_output=True, text=True, check=check, timeout=60).stdout
    except subprocess.TimeoutExpired:
        say("     (adb shell %s timed out)" % " ".join(a)[:80])
        return ""


def shot(name):
    n[0] += 1
    p = os.path.join(OUT, "%02d-%s.png" % (n[0], name))
    with open(p, "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    return p


def say(t):
    print(t, flush=True)
    log.write(t + "\n")
    log.flush()


def nodes():
    for _ in range(3):
        sh("uiautomator", "dump", "/sdcard/u.xml")
        x = subprocess.run(["adb", "exec-out", "cat", "/sdcard/u.xml"], capture_output=True, text=True).stdout
        try:
            return list(ET.fromstring(x).iter("node"))
        except ET.ParseError:
            time.sleep(1)
    return []


def texts():
    return [(e.get("text") or "") + " " + (e.get("content-desc") or "") for e in nodes()]


def find(words, exact=False):
    for e in nodes():
        t = (e.get("text") or "").strip()
        d = (e.get("content-desc") or "").strip()
        if (t == words or d == words) if exact else (words.lower() in t.lower() or words.lower() in d.lower()):
            b = [int(v) for v in re.findall(r"\d+", e.get("bounds"))]
            return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
    return None


def wait(words, secs=15, exact=False):
    end = time.time() + secs
    while time.time() < end:
        p = find(words, exact)
        if p:
            return p
        time.sleep(1)
    return None


def tap(words, secs=15, exact=False, hold=False):
    p = wait(words, secs, exact)
    if not p:
        return False
    if hold:
        sh("input", "swipe", str(p[0]), str(p[1]), str(p[0]), str(p[1]), "900")
    else:
        sh("input", "tap", str(p[0]), str(p[1]))
    time.sleep(1.5)
    return True


def step(name, ok, why=""):
    pic = shot(name)
    say(("ok   " if ok else "FAIL ") + name + ("" if ok else "  (" + why + ")") + "  " + os.path.basename(pic))
    if not ok:
        problems.append(name)


def scroll_to(words, tries=12):
    for _ in range(tries):
        if find(words):
            return True
        sh("input", "swipe", "360", "1250", "360", "650", "400")
        time.sleep(1)
    return bool(find(words))


def home():
    sh("input", "keyevent", "KEYCODE_HOME")
    time.sleep(2)


def open_capabilities():
    home()
    sh("input", "swipe", "360", "520", "360", "520", "1000")  # hold empty home
    time.sleep(1.5)
    if tap("What Boldly can do"):
        return True
    if tap("Your home"):  # older menus keep it in a group
        return tap("What Boldly can do")
    return False


def start(extra=None):
    cmd = ["am", "start", "-W", "-n", APP + "/.HomeActivity"]
    if extra:
        cmd += extra
    sh(*cmd)
    time.sleep(3)


# ---- No "can add N things" notice for plugins on home --------------------------
home()
time.sleep(4)
step("no-offer-notice", not find("things Boldly can do"), "home shows the app-offer notice for a plugin")

# ---- BBC: turned on from the list, run, turned off ----------------------------
home()
ok = open_capabilities()
step("capabilities-open", ok, "no What Boldly can do in the hold menu")
step("bbc-waiting", scroll_to("BBC News"), "BBC News isn't among the plugins waiting")
tap("BBC News")
step("bbc-approve", bool(wait("Use BBC News in Boldly?")), "no approval sheet")
say("     sheet says: " + " | ".join(t.strip() for t in texts() if "feeds.bbci.co.uk" in t or "plugin" in t.lower())[:400])
step("bbc-reaches-shown", bool(find("feeds.bbci.co.uk")), "the sheet doesn't say which site it reaches")
tap("Turn on", exact=True)
time.sleep(2)
open_capabilities()
step("bbc-on-listed", scroll_to("BBC tech and science"), "no BBC tech and science after turning on")
tap("BBC tech and science")
# A read asks once.
if wait("Allow", 8, exact=True):
    shot("bbc-asks-once")
    tap("Allow", exact=True)
time.sleep(12)  # the feeds, over the network
body = " ".join(texts())
step("bbc-ran", " ago" in body and "BBC News" in body and "Couldn't" not in body, "no stories shown: " + body[:300])
if False: step("bbc-ran-old", ("BBC" in body and ("items" in body.lower() or len(body) > 400)) and "didn't work" not in body.lower() and "said" not in body, "no stories shown: " + body[:300])
# Stories show their pictures: a big one first, then small ones beside the words.
time.sleep(5)
def pics():
    out = []
    for e in nodes():
        if e.get("class") == "android.widget.ImageView":
            b = [int(v) for v in re.findall(r"\d+", e.get("bounds"))]
            out.append((b[2] - b[0], b[3] - b[1]))
    return out
ps = pics()
say("     pictures (w,h): %s" % ps[:12])
step("bbc-big-picture", any(w > 500 and h > 250 for w, h in ps), "no big lead picture")
step("bbc-small-pictures", sum(1 for w, h in ps if 150 < w < 400 and 100 < h < 300) >= 2, "no thumbnails beside stories")
sh("input", "swipe", "360", "1200", "360", "500", "500")
time.sleep(4)
step("bbc-pictures-scrolled", sum(1 for w, h in pics() if 150 < w < 400) >= 2, "no thumbnails further down")
sh("input", "swipe", "360", "500", "360", "1300", "500")
time.sleep(1)
# Tapping a story opens it outside Boldly.
first = None
for e in nodes():
    t = (e.get("text") or "")
    if " ago" in t and "BBC" in t:
        b = [int(v) for v in re.findall(r"\d+", e.get("bounds"))]
        first = ((b[0] + b[2]) // 2, b[1] - 20)
        break
if first:
    sh("input", "tap", str(first[0]), str(first[1]))
    time.sleep(6)
    top = sh("dumpsys", "activity", "activities")
    resumed = [l for l in top.splitlines() if "ResumedActivity" in l]
    step("bbc-story-opens", bool(resumed) and APP + "/" not in resumed[0], "still in Boldly: " + (resumed[0] if resumed else "?"))
else:
    step("bbc-story-opens", False, "no story row with a time to tap")
home()
# Offline: a plain message.
sh("svc", "wifi", "disable"); sh("svc", "data", "disable"); time.sleep(4)
open_capabilities()
scroll_to("BBC tech and science")
tap("BBC tech and science")
time.sleep(8)
step("bbc-offline-says-so", bool(find("Couldn't reach BBC News")), "no plain offline message: " + " ".join(texts())[:300])
sh("svc", "wifi", "enable"); sh("svc", "data", "enable"); time.sleep(6)
home()
open_capabilities()
scroll_to("BBC tech and science")
tap("BBC tech and science", hold=True)
step("bbc-hold-menu", bool(wait("Turn off BBC News")), "no Turn off in its hold menu")
tap("Turn off BBC News")
time.sleep(2)
open_capabilities()
scroll_to("BBC News")
step("bbc-off", not find("BBC tech and science") and bool(find("BBC News")), "still on after turning off")
home()

# ---- Asana: turning on opens its site to sign in ---------------------------------
start(["--es", "allow", "boldly.plugin/asana"])
step("asana-approve", bool(wait("Use Asana in Boldly?")), "no approval sheet")
step("asana-says-sign-in", bool(find("sign in")), "the sheet doesn't say you'll sign in")
tap("Turn on", exact=True)
time.sleep(10)
top = sh("dumpsys", "activity", "activities")
site = "SiteActivity" in top.split("mResumedActivity")[1][:300] if "mResumedActivity" in top else "SiteActivity" in top
step("asana-site-opens", site and bool(find("Done", exact=True)), "SiteActivity isn't on screen")
step("asana-page-loaded", any("asana" in t.lower() or "log in" in t.lower() or "sign" in t.lower() for t in texts()), "the page shows nothing from Asana")
tap("Done", exact=True)
home()
# Not signed in: running it says so plainly.
open_capabilities()
scroll_to("My tasks in Asana")
tap("My tasks in Asana")
if wait("Allow", 8, exact=True):
    tap("Allow", exact=True)
time.sleep(30)
step("asana-not-signed-in-says-so", bool(find("Sign in to Asana first")), "no plain sign-in message: " + " ".join(texts())[:300])
home()
# Its capabilities offer Open Asana.
open_capabilities()
scroll_to("My tasks in Asana")
tap("My tasks in Asana", hold=True)
step("asana-open-in-menu", bool(wait("Open Asana")), "no Open Asana in the hold menu")
home()

# ---- A plugin sent back by an agent: shown before it's added -----------------------
answer = ("Here's your plugin:\n\n<!-- boldly:file plugins/hn/plugin.cue -->\n```cue\nname: \"hn\"\ntitle: \"Hacker News front page\"\n"
          "reads: front: {\n\ttitle: \"Hacker News front page\"\n\tfeed: [\"https://hnrss.org/frontpage\"]\n\tmax: 10\n}\n```\n")
with open("/tmp/answer.md", "w") as f:
    f.write(answer)
subprocess.run(["adb", "push", "/tmp/answer.md", "/sdcard/Download/answer.md"], capture_output=True)
sh("am", "start", "-W", "-a", "android.intent.action.SEND", "-t", "text/plain", "--es", "android.intent.extra.TEXT", "'" + answer.replace("'", "'\\''") + "'", "-n", APP + "/.OpenActivity")
time.sleep(4)
step("agent-plugin-shown", bool(wait("the plugin Hacker News", 10)), "the plugin isn't described before it's added")
step("agent-plugin-not-yet-added", "plugin.cue" not in sh("ls", "/sdcard/Android/data/%s/files/boldly/plugins/hn/" % APP), "it was written before the person said yes")
if tap("Try it", exact=True) or tap("Apply", exact=True) or tap("Keep", exact=True):
    time.sleep(3)
    shot("agent-plugin-kept")
    if find("Keep", exact=True):
        tap("Keep", exact=True)
time.sleep(2)
step("agent-plugin-written", "plugin.cue" in sh("ls", "/sdcard/Android/data/%s/files/boldly/plugins/hn/" % APP), "not written after saying yes")
home()
open_capabilities()
step("agent-plugin-waiting", scroll_to("Hacker News front page"), "not among the plugins waiting")

say("actions.log:\n" + sh("cat", "/data/data/%s/files/actions.log" % APP)[-3000:])
crash = subprocess.run(["adb", "logcat", "-d", "-b", "crash"], capture_output=True, text=True).stdout
open(os.path.join(OUT, "crash.txt"), "w").write(crash)
if APP in crash:
    problems.append("crash")
    say("FAIL Boldly crashed:\n" + crash[-2000:])
say("%d problems" % len(problems) if problems else "all good")
sys.exit(1 if problems else 0)
