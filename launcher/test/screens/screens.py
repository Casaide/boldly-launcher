"""Boldly's screens, used the way people use them, on a running emulator.

    python3 test/screens/screens.py walk      every screen, every way out
    python3 test/screens/screens.py core      the quick part of walk (pull requests)
    python3 test/screens/screens.py rest      the rest of walk
    python3 test/screens/screens.py setups    old and damaged folders
    python3 test/screens/screens.py persona NAME [steps] [seed]
SCREENS_OUT is where pictures and report.md go (screens-out).

run.sh installs Boldly and calls this. Python's standard library and adb
only. Home is drawn by Boldly, so uiautomator can't see its tiles: Boldly
says what's open and where each tile is through
`dumpsys activity casa.cassidy.boldly/.HomeActivity state` (HomeActivity.dump).

After every step the same things must hold, whatever the step was:
  - Boldly is still running (no crash, no "isn't responding").
  - All apps is open or closed, never resting part way (a sheet stuck a
    little way up covers the dock and eats every tap there).
After every way out (Back, Home, another app and back), home is clean:
nothing open over it, and a dock tile opens its app.
A failure saves a picture and what Boldly said, and the run goes on, so
one run lists every problem.
"""
import os
import random
import re
import subprocess
import sys
import time

APP = "casa.cassidy.boldly"
HOME = APP + "/.HomeActivity"
OUT = "screens-out"
FOLDER = "/sdcard/Android/data/%s/files/boldly" % APP

failures = []
steps = []
size = (720, 1600)


# --- adb -----------------------------------------------------------------

def sh(cmd, timeout=30):
    try:
        r = subprocess.run(["adb", "shell", cmd], capture_output=True, text=True, timeout=timeout)
        return r.stdout.replace("\r", "")
    except subprocess.TimeoutExpired:
        return ""


def note(text):
    steps.append(text)
    print("  " + text, flush=True)


def pause(s):
    time.sleep(s)


# --- what's on screen ----------------------------------------------------

def state():
    """Boldly's own account of its screen: {"sheet": [...], "layer": [[...], ...], "tile": [...]}."""
    got = {"layer": [], "tile": []}
    for line in sh("dumpsys activity %s state" % HOME).splitlines():
        parts = line.strip().split(" ")
        key = parts[0]
        if key in ("layer", "tile"):
            got[key].append(parts[1:])
        elif key in ("resumed", "sheet", "pages", "menu", "arrange", "touch"):
            got[key] = parts[1:]
    return got


def top():
    """The package of the activity in front."""
    out = sh("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity' | head -1")
    m = re.search(r"u0 ([\w.]+)/", out)
    return m.group(1) if m else ""


def alive():
    return sh("pidof %s" % APP).strip() != ""


def words():
    """Every text and content description uiautomator sees, with its centre."""
    for _ in range(3):
        sh("uiautomator dump /sdcard/ui.xml > /dev/null 2>&1", timeout=20)
        xml = sh("cat /sdcard/ui.xml")
        if "<hierarchy" in xml:
            break
        pause(1)
    found = []
    for node in re.findall(r"<node [^>]*>", xml):
        attr = dict(re.findall(r'([\w-]+)="([^"]*)"', node))
        label = attr.get("text") or attr.get("content-desc") or ""
        if attr.get("package") != APP and not attr.get("package", "").startswith("android"):
            continue
        box = list(map(int, re.findall(r"\d+", attr.get("bounds", ""))))
        if len(box) == 4 and box[2] > box[0] and box[3] > box[1]:
            found.append({"label": label, "x": (box[0] + box[2]) // 2, "y": (box[1] + box[3]) // 2,
                          "click": attr.get("clickable") == "true"})
    return found


def find(label):
    for w in words():
        if w["label"] == label:
            return w
    for w in words():
        if w["label"].startswith(label):
            return w
    return None


# --- hands ----------------------------------------------------------------

def tap(x, y, why=""):
    note("tap %d,%d %s" % (x, y, why))
    sh("input tap %d %d" % (x, y))


def press(label, wait=1.5):
    w = find(label)
    if not w:
        return False
    tap(w["x"], w["y"], label)
    pause(wait)
    return True


def hold(x, y, ms=900, why=""):
    note("hold %d,%d %dms %s" % (x, y, ms, why))
    sh("input swipe %d %d %d %d %d" % (x, y, x, y, ms))


def swipe(x1, y1, x2, y2, ms, why=""):
    note("swipe %d,%d -> %d,%d in %dms %s" % (x1, y1, x2, y2, ms, why))
    sh("input swipe %d %d %d %d %d" % (x1, y1, x2, y2, ms))


def finger(kind, x, y):
    sh("input motionevent %s %d %d" % (kind, x, y))


def drag_and_stop(x, y1, y2, then, why=""):
    """Puts a finger down, drags part way, and while it's still down `then`
    happens (Home, the screen going off, another app...). Then it lifts."""
    note("finger down at %d,%d, drag to %d, then %s while held %s" % (x, y1, y2, then.__name__, why))
    finger("DOWN", x, y1)
    n = 6
    for i in range(1, n + 1):
        finger("MOVE", x, y1 + (y2 - y1) * i // n)
    then()
    finger("UP", x, y2)


def key(code, why=""):
    note("key %s %s" % (code, why))
    sh("input keyevent %s" % code)


def back():
    key("BACK")


def home_key():
    key("HOME")


def nothing():
    pass


def screen_off_on():
    key("POWER", "(screen off)")
    pause(1.5)
    key("WAKEUP")
    sh("wm dismiss-keyguard")
    pause(1)


def other_app():
    note("another app opens (Settings)")
    sh("am start -W -a android.settings.SETTINGS > /dev/null")
    pause(1.5)


def shade():
    note("notification shade down and up")
    sh("cmd statusbar expand-notifications")
    pause(1)
    sh("cmd statusbar collapse")


def leave_by_back():
    """Another app, then Back to Boldly: Boldly is resumed, not sent Home."""
    other_app()
    back()
    pause(1.5)
    if top() != APP:
        back()
        pause(1)


def leave_by_home():
    other_app()
    home_key()
    pause(1.5)


def leave_by_recents():
    """Another app, then Boldly again the way a swipe between apps brings it."""
    other_app()
    note("back to Boldly as from recent apps")
    sh("am start -W -n %s > /dev/null" % HOME)
    pause(1.5)


# --- what must hold --------------------------------------------------------

def fail(what):
    n = len(failures) + 1
    shot = "%s/fail-%02d.png" % (OUT, n)
    subprocess.run("adb exec-out screencap -p > %s" % shot, shell=True)
    said = sh("dumpsys activity %s state" % HOME)
    failures.append({"what": what, "shot": shot, "steps": steps[-12:], "state": said})
    print("FAIL %d: %s" % (n, what), flush=True)


def at_rest(where):
    """All apps is open or closed within a moment of letting go, never part way."""
    if not alive():
        return fail("Boldly stopped (%s)" % where) or False
    for _ in range(10):
        s = state()
        if s.get("sheet", ["?"])[0] != "between":
            return True
        pause(0.25)
    fail("All apps is resting part way up after %s (sheet %s)" % (where, " ".join(state().get("sheet", []))))
    return False


def crashed():
    out = subprocess.run(["adb", "logcat", "-d", "-b", "crash"], capture_output=True, text=True).stdout
    anr = sh("dumpsys activity processes | grep -c 'notResponding=true'").strip()
    return ("Process: " + APP) in out or (anr not in ("", "0"))


def clean(where, page_ok=False):
    """Home with nothing over it: All apps closed, no menu, no sheet, no page.
    A page beside home may stay when coming back the way you left (page_ok):
    only Home always goes back to home itself."""
    if not at_rest(where):
        return False
    pause(0.8)
    if top() != APP:
        return fail("Boldly isn't in front after %s (%s is)" % (where, top())) or False
    s = state()
    problems = []
    if s.get("sheet", ["?"])[0] != "closed":
        problems.append("All apps is " + s.get("sheet", ["?"])[0])
    if s.get("menu", ["false"])[0] == "true":
        problems.append("the hold menu is open")
    if s.get("arrange", ["false"])[0] == "true":
        problems.append("a list is open over home")
    if not page_ok and not at_home_page(s):
        problems.append("a page beside home is showing (%s)" % s["pages"][0])
    for l in s["layer"]:
        problems.append("%s is open over home" % " ".join(l))
    if problems:
        return fail("Home isn't clean after %s: %s" % (where, ", ".join(problems))) or False
    return True


def dock_works(where):
    """The bottom of the screen answers: a dock tile opens its app."""
    # A page beside home may be showing (some exits keep it on purpose), and
    # the dock moves away with home: go back to home first, as a person would.
    if not at_home_page(state()):
        home_key()
        pause(1.5)
    tiles = [t for t in state()["tile"] if t[0] == "dock"]
    if not tiles:
        return fail("No dock tiles after %s" % where) or False
    x, y = int(tiles[0][1]), int(tiles[0][2])
    tap(x, y, "dock: " + " ".join(tiles[0][3:]))
    for _ in range(8):
        pause(0.5)
        if top() not in (APP, ""):
            break
    opened = top()
    home_key()
    pause(1.5)
    if opened in (APP, ""):
        return fail("Tapping %s in the dock did nothing after %s" % (" ".join(tiles[0][3:]), where)) or False
    return True


def ways_out(name, show, optional=False):
    """Opens something with show() and leaves it every way people do; home
    must be clean each time and the dock must answer at the end."""
    print("== " + name, flush=True)
    exits = [
        ("Back", back_out),
        ("Home", home_key),
        ("another app, then Back", leave_by_back),
        ("another app, then Home", leave_by_home),
        ("another app, then recent apps", leave_by_recents),
        ("the screen off and on", screen_off_on),
    ]
    for label, leave in exits:
        if show() is False:
            if optional:
                print("   (no %s here: skipped)" % name, flush=True)
            else:
                fail("Couldn't open %s (sheet %s, menu %s)" % (name, " ".join(state().get("sheet", [])), " ".join(state().get("menu", []))))
            reset()
            return
        pause(1)
        if top() != APP:
            # It opened another app (a file picker, Settings): Home brings Boldly back clean.
            home_key()
            clean("%s, which opened %s, left by Home" % (name, top() or "another app")) or reset()
            break
        at_rest("opening " + name)
        leave()
        if not clean("%s, left by %s" % (name, label), page_ok=label in ("another app, then Back", "another app, then recent apps", "the screen off and on")):
            reset()
    dock_works(name)


def at_home_page(s):
    try:
        return abs(float(s.get("pages", ["0"])[0])) < 0.01
    except ValueError:
        return False


def back_out():
    """Back, again and again, as someone does to get home: at most five."""
    for _ in range(5):
        back()
        pause(0.8)
        if _clean_now():
            return


def _clean_now():
    s = state()
    return (top() == APP and s.get("sheet", ["?"])[0] == "closed" and s.get("menu", ["false"])[0] != "true"
            and s.get("arrange", ["false"])[0] != "true" and not s["layer"]
            and at_home_page(s))


def reset():
    """Back to a clean home whatever happened, so the next check starts fresh."""
    for _ in range(3):
        home_key()
        pause(1)
        if _clean_now():
            return
    note("restart Boldly")
    sh("am force-stop " + APP)
    sh("am start -W -n %s > /dev/null" % HOME)
    pause(4)


# --- places on screen -----------------------------------------------------

def bottom():
    """Just above the dock, where a swipe up to All apps starts."""
    tiles = [t for t in state()["tile"] if t[0] == "dock"]
    y = min((int(t[2]) for t in tiles), default=size[1] - 200)
    return size[0] // 2, y - 120


def empty():
    """Empty home space: between the date and the tiles."""
    return size[0] // 2, size[1] * 45 // 100


# --- the screens ----------------------------------------------------------

def open_all_apps():
    x, y = bottom()
    swipe(x, y, x, size[1] // 5, 150, "(flick up)")
    pause(1)
    if state().get("sheet", ["?"])[0] == "open":
        return True
    # Ignored: say so, and whether a second try a moment later works.
    first = " ".join(state().get("touch", ["?"]))
    pause(2)
    swipe(x, y, x, size[1] // 5, 150, "(flick up again)")
    pause(1)
    again = state().get("sheet", ["?"])[0] == "open"
    over = "; ".join(" ".join(l) for l in state()["layer"]) or "nothing over home"
    fail("A flick up didn't open All apps" + (" (a second one, 3 s later, did)" if again else " (nor did a second one)") + "; " + over + "; the ignored touch: " + first)
    return again


def open_menu():
    x, y = empty()
    hold(x, y, 1000, "(empty space)")
    pause(1)
    return state().get("menu", ["false"])[0] == "true"


def open_page(direction):
    def go():
        y = size[1] // 2
        a, b = (size[0] - 60, 60) if direction == "left" else (60, size[0] - 60)
        swipe(a, y, b, y, 200, "(to the page on the %s)" % direction)
        pause(1)
        return not at_home_page(state())
    return go


def open_catchup():
    return press("Catch up")


def all_apps_gestures():
    """The pull-up sheet: every way a finger really moves."""
    print("== All apps gestures", flush=True)
    x, y = bottom()
    h = size[1]
    cases = [
        ("a slow drag a third of the way, let go", lambda: swipe(x, y, x, y - h // 3, 900)),
        ("a slow drag two thirds of the way, let go", lambda: swipe(x, y, x, y - h * 2 // 3, 900)),
        ("a tiny nudge up", lambda: swipe(x, y, x, y - 40, 300)),
        ("a flick up then at once a flick down", lambda: (swipe(x, y, x, h // 5, 120), swipe(x, h // 4, x, h - 100, 120))),
        # It depends on timing, so again, with the second flick a little later each time.
        ("a flick up, a moment, a flick down", lambda: (swipe(x, y, x, h // 5, 120), pause(0.1), swipe(x, h // 4, x, h - 100, 120))),
        ("a flick up, a longer moment, a flick down", lambda: (swipe(x, y, x, h // 5, 120), pause(0.25), swipe(x, h // 4, x, h - 100, 120))),
        ("a flick down while it's still opening", lambda: (swipe(x, y, x, h // 2, 80), swipe(x, h // 2, x, h - 100, 80))),
        ("a drag up stopped by Home", lambda: drag_and_stop(x, y, y - h // 4, home_key)),
        ("a drag up stopped by the screen going off", lambda: drag_and_stop(x, y, y - h // 4, screen_off_on)),
        ("a drag up stopped by another app", lambda: drag_and_stop(x, y, y - h // 4, other_app)),
        ("a drag up while the shade comes down", lambda: drag_and_stop(x, y, y - h // 4, shade)),
        ("a drag up held still, then let go", lambda: drag_and_stop(x, y, y - h // 4, lambda: pause(2))),
        ("a drag up that starts on the dock", lambda: swipe(x, y + 120, x, y - h // 3, 700)),
        ("a drag up from the very bottom edge", lambda: swipe(x, h - 10, x, h // 2, 400)),
    ]
    for label, do in cases:
        do()
        pause(0.4)
        if at_rest(label):
            if top() != APP:
                leave_by_recents()
            if state().get("sheet", ["?"])[0] == "open":
                back()
                pause(0.8)
            clean(label) or reset()
        else:
            reset()
    # Open, then the same from the top: down a little, down most of the way.
    for label, frac in (("a small drag down from the top of All apps", 6), ("a drag down most of the way", 1.4)):
        if open_all_apps():
            swipe(x, h // 4, x, int(h // 4 + h / frac), 800)
            pause(0.4)
            at_rest(label)
            reset()
    dock_works("All apps gestures")


def flick_after_return():
    """How soon after coming back does a flick up open All apps? People flick
    at once; a slow emulator may still be drawing its way back."""
    print("== a flick up soon after coming back", flush=True)
    x, y = bottom()
    for way, back_to in (("Home", lambda: home_key()), ("another app, then recent apps", leave_by_recents_now)):
        for wait in (0.5, 1.5, 3):
            reset()
            if way == "Home":
                back_to()
            else:
                other_app()
                back_to()
            pause(wait)
            swipe(x, y, x, size[1] // 5, 150, "(flick up %.1f s after %s)" % (wait, way))
            pause(1)
            if state().get("sheet", ["?"])[0] != "open":
                over = "; ".join(" ".join(l) for l in state()["layer"]) or "nothing over home"
                fail("A flick up %.1f s after %s didn't open All apps; %s; last touch: %s" % (wait, way, over, " ".join(state().get("touch", ["?"]))))
    reset()


def leave_by_recents_now():
    note("back to Boldly as from recent apps")
    sh("am start -n %s > /dev/null" % HOME)


def hold_menu_items():
    """Every line of the hold menu, opened, then left every way."""
    if not open_menu():
        fail("Holding empty space didn't open the menu")
        reset()
        return
    labels = [w["label"] for w in words() if w["click"] and w["label"]]
    back()
    pause(0.8)
    # Undo and the look change home on purpose; the rest are tools for building Boldly.
    skip = ("Undo", "Light", "Dark", "Auto", "Frame times", "Run scroll test", "Show frame times", "Hide frame times", "First screen")
    for label in labels:
        if label in skip:
            continue

        def show(label=label):
            if not open_menu():
                return False
            return press(label, 2)
        ways_out("menu: " + label, show)


# --- walks ------------------------------------------------------------------

def core():
    """What a pull request must not break: All apps, the hold menu, the dock."""
    reset()
    clean("start")
    dock_works("start")
    all_apps_gestures()
    flick_after_return()
    ways_out("All apps", open_all_apps)
    ways_out("the hold menu", open_menu)


def walk():
    core()
    rest()


def rest():
    """Every screen core doesn't cover."""
    reset()
    ways_out("the page on the left", open_page("right"), optional=True)
    ways_out("the page on the right", open_page("left"), optional=True)
    ways_out("catch-up", open_catchup)
    # Holding a dock app: its menu, and every line in it (widgets, shortcuts).
    def hold_dock():
        t = [t for t in state()["tile"] if t[0] == "dock"][0]
        hold(int(t[1]), int(t[2]), 1000, "dock: " + " ".join(t[3:]))
        pause(1)
        return True
    ways_out("a dock app's menu", hold_dock)
    hold_menu_items()


def setups():
    """Old and damaged folders: Boldly must still open and the dock answer."""
    here = os.path.join(os.path.dirname(os.path.abspath(__file__)), "setups")
    for name in sorted(os.listdir(here)):
        print("== setup " + name, flush=True)
        sh("am force-stop " + APP)
        sh("rm -rf %s && mkdir -p %s" % (FOLDER, FOLDER))
        subprocess.run(["adb", "push", os.path.join(here, name) + "/.", FOLDER], capture_output=True)
        sh("am start -W -n %s > /dev/null" % HOME)
        pause(6)
        if not alive() or crashed():
            fail("Boldly didn't open with the %s folder" % name)
            subprocess.run(["adb", "logcat", "-c", "-b", "crash"])
            continue
        at_rest("opening with the %s folder" % name)
        dock_works("opening with the %s folder" % name)
    sh("am force-stop " + APP)
    sh("rm -rf " + FOLDER)
    sh("am start -W -n %s > /dev/null" % HOME)
    pause(5)


# --- personas ---------------------------------------------------------------
# Kinds of people, each a mix of what they do and how fast. A run is one
# seed: the same seed does the same things, so a failure can be replayed.

def random_tap(r):
    found = [w for w in words() if w["click"]]
    if found and r.random() < 0.7:
        w = r.choice(found)
        tap(w["x"], w["y"], w["label"])
    else:
        tap(r.randrange(40, size[0] - 40), r.randrange(120, size[1] - 40), "(anywhere)")


def actions(r):
    x, y = bottom()
    h, w = size[1], size[0]
    return {
        "tap": lambda: random_tap(r),
        "flick up": lambda: swipe(x, y, x, h // 5, r.randint(80, 160)),
        "flick down": lambda: swipe(x, h // 4, x, h - 100, r.randint(80, 160)),
        "slow drag up": lambda: swipe(x, y, x, y - r.randint(h // 8, h * 3 // 4), r.randint(600, 1500)),
        "half drag, let go": lambda: swipe(x, y, x, y - r.randint(h // 6, h // 2), r.randint(300, 900)),
        "drag, then Home": lambda: drag_and_stop(x, y, y - r.randint(h // 8, h // 2), home_key),
        "drag, then another app": lambda: drag_and_stop(x, y, y - r.randint(h // 8, h // 2), other_app),
        "drag, then screen off": lambda: drag_and_stop(x, y, y - r.randint(h // 8, h // 2), screen_off_on),
        "sideways": lambda: swipe(*((w - 60, h // 2, 60, h // 2) if r.random() < 0.5 else (60, h // 2, w - 60, h // 2)), r.randint(120, 500)),
        "half sideways": lambda: swipe(w // 2, h // 2, w // 2 + r.choice((-1, 1)) * r.randint(60, w // 3), h // 2, r.randint(300, 900)),
        "hold": lambda: hold(r.randrange(60, w - 60), r.randrange(300, h - 120), r.randint(700, 1500)),
        "hold empty space": lambda: hold(*empty(), ms=1000),
        "Back": back,
        "Home": home_key,
        "another app, Back": leave_by_back,
        "another app, recents": leave_by_recents,
        "shade": shade,
        "screen off": screen_off_on,
        "type": lambda: (note("type hello"), sh("input text hello")),
        "wait": lambda: (note("wait"), pause(r.uniform(1, 4))),
    }


PERSONAS = {
    # Late for a train, one thumb: quick flicks and taps, leaves mid-way.
    "hurried": ({"tap": 6, "flick up": 5, "flick down": 4, "drag, then Home": 2, "drag, then another app": 2,
                 "another app, recents": 3, "Home": 2, "sideways": 2, "Back": 2, "screen off": 1}, 0.2),
    # New to phones like this: slow, reads, holds, goes Back a lot.
    "careful": ({"tap": 5, "slow drag up": 4, "hold": 3, "hold empty space": 2, "Back": 5, "wait": 3,
                 "half drag, let go": 2, "half sideways": 1}, 1.5),
    # Never still: half drags, holds, shade, screen off, everything at once.
    "fidget": ({"half drag, let go": 5, "half sideways": 4, "drag, then screen off": 2, "drag, then Home": 2,
                "hold": 3, "shade": 2, "tap": 3, "flick up": 2, "flick down": 2, "Back": 1}, 0.1),
    # Knows Boldly: the hold menu and what's in it, typing, switching apps.
    "tinkerer": ({"hold empty space": 4, "tap": 7, "type": 2, "Back": 3, "another app, Back": 2,
                  "another app, recents": 2, "sideways": 2, "flick up": 2, "Home": 1}, 0.6),
}


def persona(name, n, seed):
    weights, gap = PERSONAS[name]
    r = random.Random(seed)
    print("== persona %s, %d steps, seed %d" % (name, n, seed), flush=True)
    reset()
    table = actions(r)
    names = list(weights)
    for i in range(n):
        pick = r.choices(names, [weights[k] for k in names])[0]
        note("step %d: %s" % (i + 1, pick))
        table[pick]()
        pause(gap)
        if top() == APP:
            at_rest("%s (persona %s, seed %d, step %d)" % (pick, name, seed, i + 1)) or reset()
        if crashed():
            fail("Boldly crashed or stopped answering (persona %s, seed %d, step %d)" % (name, seed, i + 1))
            subprocess.run(["adb", "logcat", "-c", "-b", "crash"])
            reset()
        # Every so often, as anyone would: Home, and the dock must answer.
        if (i + 1) % 15 == 0:
            home_key()
            pause(1)
            clean("Home, in persona %s (seed %d, step %d)" % (name, seed, i + 1)) or reset()
            dock_works("persona %s (seed %d, step %d)" % (name, seed, i + 1))
    home_key()


# --- report -------------------------------------------------------------------

def report(title):
    path = os.path.join(OUT, "report.md")
    with open(path, "a") as f:
        f.write("## %s: %s\n\n" % (title, "all good" if not failures else "%d problem(s)" % len(failures)))
        for i, x in enumerate(failures, 1):
            f.write("%d. **%s** (`%s`)\n   - last steps: %s\n" % (i, x["what"], os.path.basename(x["shot"]), " → ".join(x["steps"])))
        f.write("\n")
    print(open(path).read())


def main():
    global OUT, size
    m = re.search(r"(\d+)x(\d+)\s*$", sh("wm size").strip())
    if m:
        size = (int(m.group(1)), int(m.group(2)))
    OUT = os.environ.get("SCREENS_OUT", OUT)
    what = sys.argv[1]
    args = sys.argv[2:]
    if what == "persona":
        name = args[0]
        n = int(args[1]) if len(args) > 1 else 60
        seed = int(args[2]) if len(args) > 2 else int(time.time()) % 100000
        os.makedirs(OUT, exist_ok=True)
        persona(name, n, seed)
        report("persona %s (seed %d)" % (name, seed))
    else:
        os.makedirs(OUT, exist_ok=True)
        {"walk": walk, "core": core, "rest": rest, "setups": setups}[what]()
        report(what)
    sys.exit(1 if failures else 0)


if __name__ == "__main__":
    main()
