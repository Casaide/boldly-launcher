# Capabilities

A capability is one thing the phone can do, named `<thing>.<verb>`: `battery.get`, `torch.on`, `wifi.scan`, `media.toggle`, `alarm.set`. Routines, widgets, apps made of files, the hold menu and Boldly Terminal all use the same list, so anything one of them can do, the others can too.

Each capability is either a **read** (only looks) or an **act** (changes something). That's what Boldly uses to decide when to ask:

- A read asks once, the first time.
- An act asks every time, unless you choose **Always**.
- Sending, paying, deleting and installing always ask.
- Every run is logged with what started it: you, a routine, a widget, Terminal or a linked computer.

## What the phone can do

Boldly writes the whole list to `capabilities.json` in the folder on every start, with each entry's `name`, `title`, `tier` (read or act), `params` (CUE constraints), a `summary`, and for reads, what each field of the answer means. Agents read that file instead of guessing what exists. In the app, hold empty space and tap **Capabilities**.

About a hundred ship today, in these groups:

| Group | Examples |
| --- | --- |
| Phone | `battery.get`, `phone.about`, `phone.notify`, `phone.vibrate`, `screen.brightness`, `screen.awake` |
| Torch, sound, volume | `torch.toggle`, `sound.mode`, `volume.set`, `speech.say`, `speech.listen` |
| Sensors | `sensors.list`, `sensors.read`, `sensors.watch` (light, motion, magnet and the rest) |
| Around you | `wifi.scan`, `wifi.link`, `bluetooth.scan`, `net.scan`, `net.ping`, `nfc.read`, `location.get` |
| Apps and media | `app.list`, `app.open`, `media.now`, `media.toggle`, `media.next` |
| Time and plans | `time.now`, `timer.start`, `alarm.set`, `event.list`, `event.create` |
| Notices and catch-up | `notice.tell`, `notification.list`, `notification.reply`, `catchup.brief` |
| Maps | `maps.directions`, `maps.search`, `maps.show` |
| Saved codes | `code.scan`, `code.list`, `code.show` |
| Working with answers | `list.where`, `list.sort`, `list.count`, `text.join`, `num.round`, `rand.pick`, `rand.int` |

## Running one

From a routine, a step is a capability: `b = battery.get`, then `$b.level` reads its answer. From Terminal: `boldly battery.get`, or `boldly try torch.set on=true` to see what an act would do without doing it. From a widget or an app's button: `{event: {name: "run", context: {name: "torch.set", with: {on: true}}}}`.

## Plugins: websites and feeds

Some things have no app worth using, or the app pushes you around: a news site where you want two sections, a tool whose mobile site nags you to install its app. A plugin is one folder in your Boldly folder, `plugins/<name>/`, that turns it into capabilities. Ask your agent to make one, or copy Boldly's examples:

- **A feed** (`bbc`): RSS or Atom feeds, cut down with `only` and `skip` words, shown as story cards with their pictures. No sign-in, no web page. Pictures load only from hosts the plugin lists, so you see every site it reaches before turning it on.
- **A website** (`asana`): Boldly keeps a hidden page on the site, where you signed in once, and the plugin's script answers each read and act from inside it, with your sign-in. No API key. The script runs only on the plugin's own site, and talks to Boldly through a channel only that site's main page can use ([androidx.webkit](https://developer.android.com/reference/androidx/webkit/WebViewCompat)).

A plugin is off until you've seen what it reads, does and which sites it reaches, and turned it on. Changing its files turns it off again. The format is in the folder's `GUIDE.md`, under Plugins; the code is [`Plugins.kt`](../launcher/app/src/main/java/casa/cassidy/boldly/Plugins.kt) and [`Sites.kt`](../launcher/app/src/main/java/casa/cassidy/boldly/Sites.kt).

## Your app can offer capabilities

Any Android app can add its own, and they work in routines, widgets, apps and Terminal like the phone's own. Nothing to link against: it's a service, a JSON file and four kinds of message.

1. **Export a service** with the action `casa.cassidy.boldly.CAPABILITIES`, and a `meta-data` named `casa.cassidy.boldly.capabilities` pointing at a raw resource.
2. **Describe what it offers** in that resource:

   ```json
   {
     "boldly": 1,
     "manifest": {
       "name": "radio",
       "verbs": {
         "lora.heard": {"title": "Radios heard lately", "tier": "read", "params": {"limit?": "int"}}
       }
     },
     "glyphs": {"lora.heard": "radio"}
   }
   ```

   Verbs show in Boldly as `<name>.<verb>` (`radio.lora.heard`). Params are CUE constraints as strings; a `?` after the name makes it optional.
3. **Answer calls** over a `Messenger`: Boldly sends what `1` (call) with `id`, `verb` and `params` (JSON text); you reply with `2` (result, `result` as JSON text) or `3` (error, `code` one of `away`, `denied`, `unknown`, `failed`, plus `text`). Watching events uses `4` and `6`. No answer in 30 seconds counts as away.
4. **Check who's calling.** Any app can bind to an exported service, so check `Binder.getCallingUid()` (or the message's `sendingUid`) and the caller's signing certificate before reading anything, and drop strangers without a reply. Boldly's signing certificate SHA-256 is `8D:D1:C4:93:7A:14:5C:10:27:07:EC:ED:36:A4:BA:9D:DB:44:1C:F8:22:F3:E3:A3:79:63:E8:71:C1:2C:AF:98`.

Boldly does its part of the trust: a new app's capabilities are **off** until the person has seen its signing certificate and every verb and turned it on. A new certificate, or verbs added or changed, turns it off again until they look.

The client side is [`Offers.kt`](../launcher/app/src/main/java/casa/cassidy/boldly/Offers.kt).
