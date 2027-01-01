# Questions and privacy

**Do I need an account?**
No. Boldly has no sign-in and no server.

**What leaves the phone?**
Nothing, unless you set it up:

- When you ask your agent for something, Boldly hands your words, its short guide and the file in question to the agent app you picked, the same as sharing to it. What that app does with it is up to that app.
- If you link a computer, files and answers go between the phone and that computer as end-to-end encrypted Nostr messages, through the relays the link names. Boldly only listens while it's on screen.
- If you link a media server (Videos), the phone talks to that server directly.
- Map buttons hand places to your map app.

Catch-up reads your notifications on the phone, to say who wrote; they're never sent anywhere. There are no ads, no analytics and no crash reporting.

**Why does it ask for so many permissions?**
Each capability needs the permission behind it (Bluetooth for `bluetooth.scan`, the camera for `code.scan` and the torch, and so on). Android asks the first time something uses one, not at install, and a capability you never use never asks.

**Can a file or an agent break my phone?**
A file that can't be read is ignored and the last good copy stays, with the reason in `status.json`. If Boldly ever closes unexpectedly on start, it opens a plain home next time and offers Undo. Your other apps are never touched.

**What runs in the background?**
Routines with `time.every` run on Android's own schedule, and `when` routines on the events they name. Boldly keeps no background service of its own; if you allow notification access (for catch-up and what's playing), Android keeps that listener connected. An app made of files stops everything when you leave it.

**Which Android versions?**
Android 11 or newer. The moving lines need Android 13.

**Is it on Play or F-Droid?**
Boldly is on [Google Play](https://play.google.com/store/apps/details?id=casa.cassidy.boldly). New versions come out on GitHub first and reach Play a little later, so for the newest, install with Obtainium from this repo's releases; see the [README](../README.md#get-it). Boldly Terminal is only on GitHub. F-Droid: not yet.

**Something's wrong, or missing?**
[Open an issue](https://github.com/Casaide/boldly-launcher/issues/new/choose).
