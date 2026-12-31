# The folder

Your home screen is a folder of small text files. Boldly watches it, so saving a file changes home within about a second, whoever saved it: you, your agent, a script or a computer you've linked.

`Android/data/casa.cassidy.boldly/files/boldly/`

| File | What it holds |
| --- | --- |
| `home.cue` | The clock, the date, cards, and the apps, folders, widgets and routines above the dock. |
| `dock.cue` | The apps along the bottom. |
| `theme.cue` | The background, colours, light or dark, how the lines move. |
| `menu.cue` | What holding an empty spot (or an app) offers. |
| `agents.cue` | Your agent apps, and which one is the default. |
| `maps.cue` | Which map app gets directions. |
| `catchup.cue` | What catch-up shows: who wrote, missed calls. |
| `widgets/<name>.cue` | One widget each: a small live view on home, or one capability's answer (a reading). |
| `pages/<name>.cue` | A page beside home: search, widgets, apps. `home.cue` says which sit to the left and right. |
| `plugins/<name>/` | A website or a feed turned into capabilities. See [Capabilities](capabilities.md#plugins-websites-and-feeds). |
| `backgrounds/` | Your own pictures for the background. |
| `routines/<name>.cue` | Your routines, in [Subroutine](routines.md). |
| `apps/<name>/` | A full-screen [app made of files](apps.md). |
| `apps.json` | Written by Boldly: every app on the phone and which fills each role. Read it, don't edit it. |
| `capabilities.json` | Written by Boldly: everything the phone can do. See [Capabilities](capabilities.md). |
| `status.json` | Written by Boldly after every change: which files were used, and any problems. |
| `GUIDE.md`, `CORE.md` | The full reference, and the short guide agents get. |

## CUE, briefly

The files are [CUE](https://cuelang.org): `key: value`, one a line, no outer braces, quotes only for text, `//` comments (Boldly keeps them when it saves). JSON is valid CUE, so JSON works too, and older `.json` files are still read.

```cue
// theme.cue
background: "strands/flight"
accent: "#1F6CC4"
look: "auto"
drift: "gentle"
```

Apps are package names (`"org.mozilla.firefox"`) or roles that mean whichever app the phone uses: `"@phone"`, `"@messages"`, `"@camera"`, `"@browser"`, `"@maps"`, `"@music"`, `"@calendar"`, `"@agent"`, `"@terminal"` and more.

## What happens to a bad file

A key Boldly doesn't know is skipped and noted. A file that can't be read at all (a typo, a wrong type, too many items) is ignored, the last copy that worked stays on screen, and `status.json` says why. An app that isn't installed is left out and noted. Nothing you write can stop the phone from reaching its apps.

When you drag apps around by hand, Boldly writes that into `home.cue` and `dock.cue`, keeping your other keys, so read a file again before editing it.

Every field of every file is in [`GUIDE.md`](../launcher/app/src/main/assets/boldly/GUIDE.md).
