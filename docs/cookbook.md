# Cookbook

Bigger things people have made in Boldly, each with what you'd ask your agent and the files that come back. Copy any of them, change them, and [share yours](https://github.com/Casaide/boldly-launcher/issues/new?template=share.yml).

Each recipe also says what's **underneath**. Boldly ships native capabilities for the hard parts (the camera, drawing barcodes, talking to a media server, playing video, sensors), and the recipe is the files that put them together into something you use. An agent can write and rewrite the files in a minute; the capabilities come with Boldly, or from an [app that offers its own](capabilities.md#your-app-can-offer-capabilities).

- [Your loyalty cards in the hold menu](#your-loyalty-cards-in-the-hold-menu)
- [Your films and series](#your-films-and-series)
- [A page of pictures from a feed](#a-page-of-pictures-from-a-feed)
- [The torch that knows when it's dark](#the-torch-that-knows-when-its-dark)
- [A strip with what matters right now](#a-strip-with-what-matters-right-now)
- [Tell me when the car is near](#tell-me-when-the-car-is-near)
- [A calmer home by night](#a-calmer-home-by-night)
- [Bedtime in one tap](#bedtime-in-one-tap)

## Your loyalty cards in the hold menu

<p align="center"><img src="media/codes.webp" width="300" alt="A recording: an agent's answer adds Codes to the hold menu; holding home and tapping Codes lists the saved cards; tapping one shows its code full screen"></p>

> "Put my loyalty cards in the hold menu, so I can show one at the till without opening an app."

Hold empty space, tap **Codes**, and your cards open right there in the menu; tap one and it fills the screen, bright, for the scanner at the till.

```cue
// menu.cue
items: [
	{app: "@agent"},
	{
		label: "Codes"
		read: "code.list"
		path: "codes"
		each: {label: "{name}", line: "{line}", mark: "{mark}", hue: "{colour}", run: "code.show", with: {code: "{id}"}}
		empty: {label: "Scan a code", run: "code.scan"}
	},
	{do: "look"},
	{do: "undo"},
]
```

Any capability that gives a list can open inside the menu the same way: your recent files, the radios around you, what's on today.

There's also a full **Codes** app made of files ([`apps/codes/`](../launcher/app/src/main/assets/boldly/apps/codes)), a grid of your cards with Scan and From a picture.

**Underneath:** `code.scan` (the camera, reading QR codes and barcodes), `code.show` (drawing the code full screen and bright), `code.list`, `code.save`, `code.pick` (from a screenshot). These are native, built on zxing-cpp. What a code says never goes in the folder: codes stay in Boldly's own storage, and `code.list` gives names and kinds only.

## Your films and series

<p align="center"><img src="media/videos.webp" width="300" alt="A recording: the Videos app with Carry on watching and New shelves of film posters, scrolling to all films"></p>

> "Make me an app for the films and series on my Jellyfin, with carry on watching first."

A full-screen app made of files: shelves of posters for carry on watching and what's new, all films, every series and its episodes, and a player that picks up where you left off on any screen.

```cue
// apps/videos/live.cue: what it reads, and how often
carry: {read: "media.resume", with: {limit: 12}, every: 30000}
new: {read: "media.latest", with: {limit: 20}, every: 300000}
films: {read: "media.list", with: {type: "movie", limit: 300}, every: 600000}
```

```cue
// apps/videos/screens/start.cue: one poster on the New shelf
{
	id: "n"
	component: "Poster"
	image: "{poster}"
	title: "{heading}"
	line: "{label}"
	action: {event: {name: "run", context: {name: "media.play", with: {id: "{id}", title: "{heading}"}}}}
}
```

```cue
// apps/videos/player.cue: what shows around the picture; delete a line to turn it off
episodes: {read: "media.list", with: {series: "{seriesId}"}, show: "list", label: "Episodes"}
next: {read: "media.next", with: {id: "{id}"}, show: "end", label: "Next episode", countdown: 10}
```

The whole app is in [`apps/videos/`](../launcher/app/src/main/assets/boldly/apps/videos). The recording uses Jellyfin's public demo server and its freely licensed films.

**Underneath:** the `media.*` capabilities (`media.link` signs in once and keeps a token sealed on the phone, never the password; `media.list`, `media.resume`, `media.latest`, `media.play`, `media.next`) and Boldly's video player, which plays the file directly when the phone can and streams otherwise, and tells Jellyfin how far you got.

## A page of pictures from a feed

<p align="center"><img src="media/page.webp" width="300" alt="A recording: swiping right on home shows a page with a search box, a picture-of-the-day widget and trains drawn as rings"></p>

> "Make a plugin for NASA's picture of the day and put it on a page to the left of home, under a search box."

Three files come back. The plugin says what it reads and every site it reaches; Boldly shows that and waits for you to turn it on:

```cue
// plugins/space/plugin.cue
name:  "space"
title: "Space pictures"
hosts: ["www.nasa.gov"]      // where the pictures come from
reads: today: {
	title: "Space picture of the day"
	feed: ["https://www.nasa.gov/feeds/iotd-feed/"]
	max: 8
}
```

A widget that is that read's answer, drawn the way its shape suggests (stories with a big first picture), read again every two hours while home is on screen:

```cue
// widgets/space.cue
title: "Space picture of the day"
reading: {call: "space.today", with: {}, view: "", every: "2h"}
```

And the page, placed by one line in `home.cue`, `pages: {left: ["left"]}`:

```cue
// pages/left.cue
items: [
	{search: "web"},
	{widget: "space", rows: 4},
]
```

You don't have to write the widget yourself: run the read from What Boldly can do and tap **Add to home as …** on its answer. The trains in the recording are a widget with made-up times, drawn by the general **Rings** part ([Rings](apps.md#rings)). **Underneath:** feeds and pictures are read by Boldly's plugin support, which only goes to hosts the plugin lists. A plugin for a website you sign in to adds a small script ([Plugins](capabilities.md#plugins-websites-and-feeds)).

## The torch that knows when it's dark

<p align="center"><img src="media/app.webp" width="300" alt="A recording: Torch by light, a dial following the light sensor as the room gets dark and bright again"></p>

> "Turn the torch on when the room goes dark, and let me drag where dark starts."

A full-screen app ([`apps/torch/`](../launcher/app/src/main/assets/boldly/apps/torch)): a dial on the light sensor with two marks you drag, an Automatic switch, and a routine that does the switching while it's on.

```subroutine
title "Torch by light"
takes dark, bright
when sensors.light as light
flow.if $light.lux < $dark for 2s once { torch.on }
flow.if $light.lux > $bright for 2s once { torch.off }
```

**Underneath:** `sensors.watch` (any sensor the phone has, at the rate you ask) and `torch.on`/`torch.off`. Everything else is files. See [Apps made of files](apps.md).

## A strip with what matters right now

> "A strip across home with the time and the battery."

```cue
// widgets/glance.cue
title: "Glance"
size: [4, 1]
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

Then `{widget: "glance", size: [4, 1]}` in `home.cue`. Widgets can also read `calendar`, `music` and `catchup`, and open a bigger view on tap. **Underneath:** nothing new; the live values come with Boldly.

## Tell me when the car is near

> "Let me know when I'm near the car, by its Bluetooth."

```subroutine
title "Car is near"
time.every 5m
around = bluetooth.scan
car = list.where in: $around.devices field: "name" op: "=" value: "Car"
flow.if $car.items notEmpty once {
  notice.tell title: "The car is near"
}
```

`once` means it tells you when the car turns up, and not again until it's gone and back. **Underneath:** `bluetooth.scan`, which asks once for nearby devices.

## A calmer home by night

> "Make home dark with slower lines and an orange accent."

```cue
// theme.cue
background: "strands/calm"
look: "dark"
accent: "#E0562B"
drift: "gentle"
```

The [Save a file, home changes](../README.md#save-a-file-home-changes) recording is this. **Underneath:** nothing; the look is all files.

## Bedtime in one tap

> "A Bedtime button on home: quiet, torch off, alarm at seven."

```subroutine
title "Bedtime"
volume.set level: 15
torch.off
alarm.set hour: 7 minute: 0 label: "Morning"
```

And `{routine: "bedtime"}` in `home.cue`. Acts ask before they run, unless you've said Always. **Underneath:** `volume.set`, `torch.off`, `alarm.set`.

More small ones are in [Routines](routines.md#recipes) and the [examples](../launcher/app/src/main/assets/boldly/examples).
