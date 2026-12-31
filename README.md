<p align="center">
  <img src="docs/media/icon.png" width="96" alt="Boldly">
</p>

<h1 align="center">Boldly</h1>

<p align="center">
  <b>Your phone, made of plain files your agent can change.</b><br>
  An Android launcher where home, dock, look, menu and routines are small text files in one folder.
</p>

<p align="center">
  <a href="https://github.com/Casaide/boldly-launcher/releases"><img alt="latest release" src="https://img.shields.io/github/v/release/Casaide/boldly-launcher?filter=boldly-*&label=release&color=1F6CC4"></a>
  <a href="#get-it"><img alt="get it with Obtainium" src="https://img.shields.io/badge/get%20it%20with-Obtainium-7B5CE0"></a>
  <a href="LICENSE"><img alt="licence: Apache-2.0" src="https://img.shields.io/badge/licence-Apache--2.0-555"></a>
</p>

<p align="center">
  <a href="#get-it"><b>Get it</b></a> ·
  <a href="#what-you-can-do">What you can do</a> ·
  <a href="docs/cookbook.md"><b>Cookbook</b></a> ·
  <a href="#make-something-pass-it-on">Make and share</a> ·
  <a href="#how-it-works">How it works</a> ·
  <a href="docs"><b>Docs</b></a>
</p>

<p align="center">
  <img src="docs/media/wake.webp" width="300" alt="A recording: the phone unlocks with a burst of coloured lines that settle into Boldly's home, the lines still moving gently">
</p>

- **It feels like a normal launcher.** Wallpaper, a clock, your apps in the dock, smooth native scrolling, and every app works the way it did. Nothing to learn on day one.
- **Ask, then Try it, or Undo.** Claude, ChatGPT, QVAC or whichever agent you use writes the files; Boldly shows you what would change, and one tap puts it back.
- **Everything is a capability.** The phone's sensors, radios and settings, other apps, and Boldly itself are over a hundred named capabilities, and plugins add any website or feed. Routines, widgets and small apps made of files combine them, and Boldly Terminal calls them from a shell.

## Get it

Boldly is new and still being tested. It runs on Android 11 or newer (the moving lines need Android 13), with no account and no Google services needed.

The easiest way to install it and get updates is [Obtainium](https://github.com/ImranR98/Obtainium). Tap one of these on your phone with Obtainium installed:

- **[Add Boldly to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fapp%2F%257B%2522id%2522%253A%2522casa.cassidy.boldly%2522%252C%2522url%2522%253A%2522https%253A%252F%252Fgithub.com%252FCasaide%252Fboldly-launcher%2522%252C%2522author%2522%253A%2522Casaide%2522%252C%2522name%2522%253A%2522Boldly%2522%252C%2522additionalSettings%2522%253A%2522%257B%255C%2522filterReleaseTitlesByRegEx%255C%2522%253A%255C%2522%255EBoldly%2520%255B0-9%255D%255C%2522%252C%255C%2522apkFilterRegEx%255C%2522%253A%255C%2522%255Eboldly-%255B0-9%255D%255C%2522%252C%255C%2522versionExtractionRegEx%255C%2522%253A%255C%2522%255Eboldly-(.%252B)%2524%255C%2522%252C%255C%2522matchGroupToUse%255C%2522%253A%255C%25221%255C%2522%252C%255C%2522versionDetection%255C%2522%253Atrue%252C%255C%2522includePrereleases%255C%2522%253Afalse%252C%255C%2522fallbackToOlderReleases%255C%2522%253Atrue%252C%255C%2522autoApkFilterByArch%255C%2522%253Atrue%252C%255C%2522updateHealthFilteredReleases%255C%2522%253A%255C%2522off%255C%2522%252C%255C%2522allowedSigningCertHashes%255C%2522%253A%255C%25228D%253AD1%253AC4%253A93%253A7A%253A14%253A5C%253A10%253A27%253A07%253AEC%253AED%253A36%253AA4%253ABA%253A9D%253ADB%253A44%253A1C%253AF8%253A22%253AF3%253AE3%253AA3%253A79%253A63%253AE8%253A71%253AC1%253A2C%253AAF%253A98%255C%2522%257D%2522%257D)**
- [Add Boldly Terminal to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fapp%2F%257B%2522id%2522%253A%2522casa.cassidy.boldly.term%2522%252C%2522url%2522%253A%2522https%253A%252F%252Fgithub.com%252FCasaide%252Fboldly-launcher%2522%252C%2522author%2522%253A%2522Casaide%2522%252C%2522name%2522%253A%2522Boldly%2520Terminal%2522%252C%2522additionalSettings%2522%253A%2522%257B%255C%2522filterReleaseTitlesByRegEx%255C%2522%253A%255C%2522%255EBoldly%2520Terminal%2520%255B0-9%255D%255C%2522%252C%255C%2522apkFilterRegEx%255C%2522%253A%255C%2522%255Eboldly-terminal-%255B0-9%255D%255C%2522%252C%255C%2522versionExtractionRegEx%255C%2522%253A%255C%2522%255Eterminal-(.%252B)%2524%255C%2522%252C%255C%2522matchGroupToUse%255C%2522%253A%255C%25221%255C%2522%252C%255C%2522versionDetection%255C%2522%253Atrue%252C%255C%2522includePrereleases%255C%2522%253Afalse%252C%255C%2522fallbackToOlderReleases%255C%2522%253Atrue%252C%255C%2522autoApkFilterByArch%255C%2522%253Atrue%252C%255C%2522updateHealthFilteredReleases%255C%2522%253A%255C%2522off%255C%2522%252C%255C%2522allowedSigningCertHashes%255C%2522%253A%255C%25228D%253AD1%253AC4%253A93%253A7A%253A14%253A5C%253A10%253A27%253A07%253AEC%253AED%253A36%253AA4%253ABA%253A9D%253ADB%253A44%253A1C%253AF8%253A22%253AF3%253AE3%253AA3%253A79%253A63%253AE8%253A71%253AC1%253A2C%253AAF%253A98%255C%2522%257D%2522%257D)

Or take the APK straight from the [releases page](https://github.com/Casaide/boldly-launcher/releases). The Obtainium links set the filters so each app only sees its own releases, pin Boldly's signing certificate, and turn off the "hidden newer releases" warning, which would otherwise always show here because each app's filter hides the other app's releases.

Then [Start here](docs/start-here.md): pick your agent, and make your first change in a couple of minutes.

## What you can do

### Ask your agent, then Try it

<p align="center">
  <img src="docs/media/agent.webp" width="300" alt="A recording: an agent's answer is shared to Boldly, which lists what would change; Try it puts a time and battery strip and a coin toss on home; the coin is tossed and says which side">
</p>

Hold empty space, open **Add**, tap **Make something with** your agent, and say what you want. Your agent answers with whole files, each under a marker line, and you share the answer back:

````markdown
<!-- boldly:file routines/coin.cue -->
```subroutine
title "Toss a coin"
side = rand.pick in: [heads, tails]
flow.give $side.value
```
````

Boldly checks each file and lists what would change. Nothing happens until you tap **Try it**, and **Undo** puts it all back. Nothing an agent sends runs by itself. [Try and Undo](docs/changes.md)


### Play with blocks

<p align="center">
  <img src="docs/media/playground.webp" width="300" alt="A recording: the Playground starts from the example Tell me when the battery is low; its blocks show the real battery level as they're built; Code shows the same routine as text">
</p>

The **Playground** puts routines together from live blocks joined by moving strands, no agent needed. Checks show their real answer as you build, things it would do only say what they'd do, and the keys underneath offer what fits next. **Code** shows the same routine as text, because it is the same routine, and **Keep it** saves it as a file. It's in the hold menu and All apps. [Playground](docs/routines.md#playground)

### Any website or feed, as capabilities

<p align="center">
  <img src="docs/media/plugin.webp" width="300" alt="A recording: an agent's answer adds a plugin for a picture-of-the-day feed; Boldly shows what it reaches before turning it on; the read shows stories with big pictures; Add to home puts it on home as a widget">
</p>

Ask your agent for a plugin and the answer is one small folder: which feeds or site to read, and what to keep. Boldly shows you everything it reaches before you turn it on. A feed needs no sign-in; a website plugin uses the site signed in as you, with no API key, for the tools whose mobile site nags you to install their app.

```cue
// plugins/space/plugin.cue
name:  "space"
title: "Space pictures"
hosts: ["www.nasa.gov"]
reads: today: {
	title: "Space picture of the day"
	feed: ["https://www.nasa.gov/feeds/iotd-feed/"]
}
```

Its reads work everywhere the phone's own do: in routines, the Playground, and on home. Any answer can go on home as a widget in the view you picked, a list, a chart, rings or one big number. [Plugins](docs/capabilities.md#plugins-websites-and-feeds) · [Any answer as a widget](docs/apps.md#any-answer-as-a-widget)

### A page beside home

<p align="center">
  <img src="docs/media/page.webp" width="300" alt="A recording: swiping right on home shows a page with a search box, a picture-of-the-day widget and trains drawn as rings round a centre">
</p>

Swipe right for a page with search, widgets and apps, like the one many launchers keep to the left of home. Each page is a file, there can be three a side, and holding any block lets you drag it somewhere else. The trains here are **Rings**, one part that draws any list round a centre: people by steps away, Bluetooth by signal, trains by minutes. [Pages beside home](docs/apps.md#pages-beside-home)

### Your loyalty cards, in the hold menu

<p align="center">
  <img src="docs/media/codes.webp" width="300" alt="A recording: an agent's answer adds Codes to the hold menu; holding home and tapping Codes lists the saved cards; tapping one shows its code full screen">
</p>

Ask for your cards in the hold menu and your agent sends back one file, `menu.cue`, with a live list read from the `code.list` capability. Hold home, tap **Codes**, tap a card, and its code fills the screen for the till. Scanning and drawing the codes are native capabilities that ship with Boldly; where the list goes, what it shows and what a tap does are all in the file. [Cookbook: loyalty cards](docs/cookbook.md#your-loyalty-cards-in-the-hold-menu)

### Your films and series

<p align="center">
  <img src="docs/media/videos.webp" width="300" alt="A recording: the Videos app with shelves of film posters from a Jellyfin server">
</p>

**Videos** is a whole app made of files: shelves for carry on watching, what's new, every film and series, and a player that carries on where you left off. Boldly brings the Jellyfin connection and the player as `media.*` capabilities; the screens, shelves and player extras are CUE files you or your agent can rearrange. [Cookbook: films and series](docs/cookbook.md#your-films-and-series)

### Save a file, home changes

<p align="center">
  <img src="docs/media/files.webp" width="300" alt="A recording: home.cue is saved and a card, a battery widget and a routine appear on home; theme.cue is saved and home turns dark, with faster lines in new colours">
</p>

The folder is `Android/data/casa.cassidy.boldly/files/boldly/`, and it's in Android's Files app too. Edit a file in place, from Terminal, or from a computer, and home redraws within a second:

```cue
// home.cue
cards: [{title: "From a file", text: "home.cue put this card here."}]
items: [
	{widget: "battery", size: [2, 1]},
	{routine: "battery-check"},
	{files: "Documents"},
]
```

If a file has a typo, Boldly keeps the last copy that worked and writes why in `status.json`, so a bad edit never leaves you with a broken phone. [The folder](docs/folder.md)


### Routines, one step a line

<p align="center">
  <img src="docs/media/routine.webp" width="300" alt="A recording: Battery check on home is tapped and says 100% left; holding it offers Run, Change it and See the code, which shows it one step a line">
</p>

Anything that acts is a routine in [Subroutine](https://github.com/Casaide/subroutine)'s syntax, the same language the [Boldly engine](https://github.com/Casaide/boldly) runs on a computer. Routines start when you tap them, on a timer, or by themselves when something happens:

```subroutine
title "Battery low"
time.every 15m
b = battery.get
flow.if $b.level < 20 once {
  phone.notify title: "Battery low" text: "${b.level}% left"
}
```

You decide what runs: reads ask once, acts ask every time unless you choose Always, and sending, paying, deleting and installing always ask. [Routines](docs/routines.md)


### Whole apps from a few files

<p align="center">
  <img src="docs/media/app.webp" width="300" alt="A recording: Torch by light, a full-screen app whose dial follows the light sensor as the room gets dark and bright again">
</p>

**Torch by light** is a full-screen app in under 100 lines: a live light sensor, a dial with draggable marks, and a routine that turns the torch on when the room has been dark for two seconds.

```cue
// apps/torch/app.cue, the important parts
live: light: {watch: "sensors", with: {sensors: "light", hz: 5}}
values: lux: {from: "light", do: "last", of: "light"}
routines: "by-light": {while: "auto", with: {dark: "/state/dark", bright: "/state/bright"}}
```

Copy the folder to a new name and the copy shows up in All apps. Widgets on home are the same idea in a smaller box. [Apps made of files](docs/apps.md)


### And from a shell

```sh
boldly                        # everything this phone can do
boldly try torch.set on=true  # what it would do, without doing it
boldly watch sensors          # live readings
boldly --json battery.get | jq .
```

[Boldly Terminal](docs/terminal.md) runs the same capabilities and routines through Boldly, with the same permission rules, plus git, vim, SSH to your computers and WebAssembly packages.

## Make something, pass it on

Everything you make in Boldly is a file, so it travels. **Share my setup** puts your whole home, with its widgets, routines and apps, in one Markdown file that anyone can open with Boldly, see what it would change, and Try. A routine or an app is just as easy to hand on: send the files, or paste them into a chat. Here's what each takes.

**A capability**, from any Android app. Export a service with the action `casa.cassidy.boldly.CAPABILITIES` and describe what it offers:

```json
{"boldly": 1,
 "manifest": {"name": "radio", "verbs": {
   "lora.heard": {"title": "Radios heard lately", "tier": "read", "params": {"limit?": "int"}}}}}
```

It shows in Boldly as `radio.lora.heard`, off until the person has seen your signing certificate and every verb. Or write one as a script in Boldly Terminal with `boldly plugin new`. [Capabilities](docs/capabilities.md)

**A plugin** is one folder, `plugins/<name>/`, like the one above. Send it, and the other phone shows what it reads and reaches before anyone turns it on.

**A routine**, in `routines/bedtime.cue`:

```subroutine
title "Bedtime"
volume.set level: 15
torch.off
alarm.set hour: 7 minute: 0 label: "Morning"
```

**A widget**, in `widgets/glance.cue`, then `{widget: "glance", size: [4, 1]}` in `home.cue`:

```cue
title: "Glance"
live: ["time", "battery"]
view: {
	root: "r"
	components: [
		{id: "r", component: "Row", align: "between", children: ["t", "b"]},
		{id: "t", component: "Text", style: "big", text: "{/time/hm}"},
		{id: "b", component: "Text", style: "big", text: "{/battery/percent}%"},
	]
}
```

Bigger ones, with the files behind them, are in the [Cookbook](docs/cookbook.md). Small ones are in [Routines](docs/routines.md#recipes) and the [examples](launcher/app/src/main/assets/boldly/examples). If you're an agent, read [For agents](docs/agents.md) first. Made one you like? [Share it](https://github.com/Casaide/boldly-launcher/issues/new?template=share.yml) so others can try it.

## How it works

```mermaid
flowchart LR
    agent["Your agent app<br>(Claude, ChatGPT, QVAC…)"] -- "answer with files<br>Try it / Undo" --> folder
    computer["A computer<br>(linked over Nostr)"] -- "files" --> folder
    you["You, in an editor<br>or Terminal"] -- "files" --> folder
    folder[("The Boldly folder<br>home · dock · theme · menu<br>widgets · routines · apps")] --> launcher["Boldly launcher<br>draws home, runs routines"]
    launcher --> caps["Capabilities<br>sensors · radios · media · alarms…"]
    apps["Other apps<br>offering capabilities"] --> caps
    terminal["Boldly Terminal<br>boldly command"] --> caps
```

Boldly draws everything natively in Kotlin with the Android framework only, no libraries, and reads the folder on every change. The folder is the whole state: back it up, share it as one Markdown file with **Share my setup**, or hand it to an agent. Every change is checked, kept as one Undo step, and logged with what made it.

## BoldlyOS, coming

The launcher is the first half. BoldlyOS is the same idea as a whole phone: calls, messages, notifications and settings as capabilities too, your agent running on the phone itself and editing the same folder, built on /e/OS with no Google services, on the Fairphone 6 first. Everything you make in Boldly carries straight over. To hear when it's ready, watch this repo's releases.

## Contributing

Bugs and ideas go in [issues](https://github.com/Casaide/boldly-launcher/issues), and the [milestones](https://github.com/Casaide/boldly-launcher/milestones) show what's planned for each release. Made a home, a routine or an app you like? Share it in an issue or a pull request. See [CONTRIBUTING.md](CONTRIBUTING.md) for building, pull requests and how releases are made, and [SECURITY.md](SECURITY.md) to report a security problem privately.

- [`launcher/`](launcher): the home screen, Kotlin with the Android framework only. `./build.sh` builds it; see its [README](launcher/README.md).
- [`terminal/`](terminal): Boldly Terminal, a Kotlin app with its Go core in [`terminal/core/`](terminal/core).
- [`docs/`](docs): these docs, and in [`docs/media/`](docs/media) the recordings with the scripts that make them on an emulator in GitHub Actions (push a branch named `demos/<anything>`).
- The engine, file formats and shared tests are in [Casaide/boldly](https://github.com/Casaide/boldly).

## Licences

The source is under the Apache License 2.0 (`LICENSE`); `NOTICE`, `launcher/NOTICE` and `terminal/NOTICE` list what each app includes.

Boldly Terminal ships git and vim (GPL v2) with ncurses, zlib, curl and Mbed TLS. Each Terminal release carries the exact source of those and the script that built them, beside the APK.
