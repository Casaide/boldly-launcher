# Screens

Boldly used the way people use it, on an Android emulator on GitHub's machines.

- **Walks** (`screens.py walk`, `core`): every screen opened, then left every way (Back, Home, another app and Back, recent apps, the screen going off), with real gestures on All apps: slow and half drags, flicks both ways, drags cut off by Home, the screen or another app.
- **What must hold:** All apps is never left resting part way, home is clean after every way out, and a dock tile opens its app.
- **Personas** (`screens.py persona hurried|careful|fidget|tinkerer [steps] [seed]`): weighted random actions at a person's pace. The report names the seed, so the same seed replays the run.
- **Setups** (`screens.py setups`, folders in `setups/`): old JSON files, cut-off CUE, wrong types. Boldly must still open and the dock answer.

Boldly tells the tests what's open with `adb shell dumpsys activity casa.cassidy.boldly/.HomeActivity state` (`HomeActivity.dump`), since uiautomator can't see the tiles it draws.

## When they run

- Pull requests that change `launcher/`: the logic checks (`test/*/check.sh`), `core` and `setups`.
- Before every Boldly release, and on a push to `try-screens/<anything>`: everything, in three parallel jobs.
- By hand: Actions › Screens › Run workflow, with what to run.

Each failure gets a picture. It's in the run's artifact, and it's also printed as base64 in the Report step's log.

## Mock users

A mock user is someone with a goal ("silence the phone at night") who sees only the screen. Push the Boldly to try as a branch named `mock/<anything>`: `.github/workflows/mock.yml` builds it, starts an emulator, and waits for steps for up to 50 minutes. The branch is deleted when the session ends.

    git clone --branch mock/<name> https://github.com/Casaide/boldly-launcher m
    sh m/launcher/test/screens/step.sh m "press Playground"

`step.sh` sends one step and prints the words on screen with their positions. It leaves the picture at `m/mock-session/step-N.png`. The steps are `tap`, `press`, `hold`, `swipe`, `type`, `back`, `home`, `wait`, `fresh` (Boldly cleared and set up as new) and `end` (see `mock.py`). A Claude session can play the mock user: give it a persona and a goal, and let it act on the pictures only. Use made-up data: the repository is public.
