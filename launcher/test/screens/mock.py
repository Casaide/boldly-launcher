"""A mock user's hands: one emulator, driven one step at a time over git.

    python3 test/screens/mock.py serve BRANCH [minutes]

Run by .github/workflows/mock.yml on a push to mock/<anything>. Someone
with write access (a person, or Claude acting as a mock user who sees only
the screen) writes the next step to mock-session/next.txt on that branch and
pushes. This performs it and pushes back mock-session/screen.png (what's on
screen now) and mock-session/screen.txt (the words on it, where they are, and
the step it answers). Only these steps exist, and nothing from the branch is
ever run as a command:

    N tap X Y            N press <words on screen>     N hold X Y [ms]
    N swipe X1 Y1 X2 Y2 [ms]                           N type <letters, digits, . , ? ! ->
    N back               N home                        N wait <seconds, at most 10>
    N fresh              (Boldly as just set up, home clean)
    N new                (a phone that has just installed Boldly: the phone's own
                          home screen, Boldly never opened, nothing allowed)
    N end

N counts up from 1; a step is done once, in order. The session ends at `end`
or after the time limit. Use made-up data only: the repository is public.
"""
import os
import re
import subprocess
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

# The emulator's own home screen apps, which setup.sh turns off.
STOCK = ("com.android.launcher3", "com.google.android.apps.nexuslauncher")
import screens as s  # noqa: E402

DIR = "mock-session"
TEXT = re.compile(r"^[A-Za-z0-9 .,?!-]{1,80}$")


def git(*args):
    return subprocess.run(["git", *args], capture_output=True, text=True)


def perform(step):
    """Does one step; returns what it did, in words, or why it didn't."""
    m = re.match(r"^\s*(\d+)\s+(\w+)\s*(.*?)\s*$", step)
    if not m:
        return None, "not a step"
    n, verb, rest = int(m.group(1)), m.group(2), m.group(3)
    nums = rest.split()
    ints = all(re.fullmatch(r"\d{1,5}", x) for x in nums)
    if verb == "tap" and len(nums) == 2 and ints:
        s.tap(int(nums[0]), int(nums[1]))
    elif verb == "hold" and len(nums) in (2, 3) and ints:
        s.hold(int(nums[0]), int(nums[1]), min(int(nums[2]) if len(nums) == 3 else 900, 5000))
    elif verb == "swipe" and len(nums) in (4, 5) and ints:
        ms = min(int(nums[4]) if len(nums) == 5 else 400, 5000)
        s.swipe(int(nums[0]), int(nums[1]), int(nums[2]), int(nums[3]), ms)
    elif verb == "press" and rest:
        if not s.press(rest, 0):
            return n, "nothing on screen says %r" % rest
    elif verb == "type" and TEXT.match(rest):
        subprocess.run(["adb", "shell", "input", "text", rest.replace(" ", "%s")])
    elif verb == "back":
        s.back()
    elif verb == "home":
        s.home_key()
    elif verb == "wait" and len(nums) == 1 and ints:
        time.sleep(min(int(nums[0]), 10))
    elif verb == "fresh":
        # Everything Boldly kept goes (folder, settings, Most used), then it starts as new.
        s.sh("am force-stop " + s.APP)
        s.sh("pm clear " + s.APP)
        subprocess.run(["sh", os.path.join(os.path.dirname(os.path.abspath(__file__)), "setup.sh")], capture_output=True)
        s.reset()
    elif verb == "new":
        # As someone who has just installed it: nothing Boldly kept, nothing
        # allowed, and the phone's own home screen is still the home screen.
        s.sh("am force-stop " + s.APP)
        s.sh("pm clear " + s.APP)
        s.sh("pm revoke %s android.permission.POST_NOTIFICATIONS" % s.APP)
        for p in STOCK:
            s.sh("pm enable %s > /dev/null 2>&1" % p)
            s.sh("cmd role add-role-holder android.app.role.HOME %s > /dev/null 2>&1" % p)
        s.sh("cmd role remove-role-holder android.app.role.HOME %s > /dev/null 2>&1" % s.APP)
        s.home_key()
        time.sleep(3)
    elif verb == "end":
        return n, "end"
    else:
        return n, "not a step this understands: %r" % step.strip()
    return n, "done: " + step.strip()


def describe(n, said):
    st = s.state()
    lines = ["step %d" % n, said, "in front: " + s.top(), "screen: %dx%d" % s.size]
    if st.get("sheet"):
        lines.append("all apps: " + st["sheet"][0])
    for t in st["tile"]:
        lines.append("tile (%s) %s at %s,%s" % (t[0], " ".join(t[3:]), t[1], t[2]))
    for w in s.words():
        if w["label"]:
            lines.append("%s %r at %d,%d" % ("button" if w["click"] else "text", w["label"], w["x"], w["y"]))
    return "\n".join(lines) + "\n"


def publish(n, said):
    time.sleep(1.2)
    subprocess.run("adb exec-out screencap -p > %s/screen.png" % DIR, shell=True)
    with open(os.path.join(DIR, "screen.txt"), "w") as f:
        f.write(describe(n, said))
    with open(os.path.join(DIR, "log.txt"), "a") as f:
        f.write("%d %s\n" % (n, said))
    git("add", DIR)
    git("commit", "-qm", "mock: step %d" % n)
    for _ in range(5):
        if git("push", "-q", "origin", "HEAD:" + BRANCH).returncode == 0:
            return
        git("pull", "-q", "--rebase", "origin", BRANCH)


def serve(minutes):
    os.makedirs(DIR, exist_ok=True)
    m = re.search(r"(\d+)x(\d+)\s*$", s.sh("wm size").strip())
    if m:
        s.size = (int(m.group(1)), int(m.group(2)))
    s.reset()
    publish(0, "ready")
    done = 0
    until = time.time() + minutes * 60
    while time.time() < until:
        time.sleep(2)
        git("pull", "-q", "--rebase", "origin", BRANCH)
        try:
            step = open(os.path.join(DIR, "next.txt")).read().strip().splitlines()[-1]
        except (OSError, IndexError):
            continue
        m = re.match(r"^\s*(\d+)", step)
        if not m or int(m.group(1)) != done + 1:
            continue
        n, said = perform(step)
        done = n
        publish(n, said)
        if said == "end":
            return
    publish(done, "time is up")


if __name__ == "__main__":
    BRANCH = sys.argv[2]
    serve(int(sys.argv[3]) if len(sys.argv) > 3 else 50)
