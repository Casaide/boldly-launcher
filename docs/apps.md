# Apps made of files

A full-screen app is a folder, `apps/<name>/`, of the same CUE files as the rest of home. It shows in All apps, and on home as `{view: "<name>"}`. Copy a folder to a new name and the copy appears on its own.

<p align="center"><img src="media/torch.png" width="250" alt="Torch by light: Torch off, the room at 0 lux on a dial with the On and Off marks, an Automatic switch and Torch on and off buttons"></p>

Boldly ships **Torch by light** ([`apps/torch/`](../launcher/app/src/main/assets/boldly/apps/torch)), which watches the light sensor and turns the torch on when the room gets dark. It's under 100 lines, and the best one to read first.

| File | What it holds |
| --- | --- |
| `app.cue` | `title`, `glyph`, `start` (the first screen), `state` (switches and levels the screens change), and `routines` it runs while open. Small apps keep everything here. |
| `live.cue` | Live sources by name: `{watch: "sensors", with: {sensors: "light", hz: 5}}` keeps taking samples; `{read: "wifi.link", every: 500}` asks a capability every 500 ms. |
| `values.cue` | Values made from sources: `{from: "light", do: "last", of: "light"}`. |
| `screens/<name>.cue` | One screen: `title`, `uses` (sources), and a `view`, or `tabs`. |
| `routines/<name>.cue` | Anything that acts, in [Subroutine](routines.md). |

Only the open screen's sources run, and everything stops when you leave. The first use asks for what it reads.

## Views

A view is a `root` id and a flat list of `components`, each with an `id`, a `component` (a part) and its props. A prop is a value, or `{path: "/v/lux"}` to read it live; text fills itself, as in `"The room is at {/v/lux} lux"`. Any part takes `show` or `hide` with a path.

Parts include `Text`, `Row`, `Column`, `Card`, `Spacer`, `Bar`, `Dial`, `Button`, `List`, `App`, and `Shelf` and `Poster` for media. Buttons take actions: `open` an app, `run` a capability or routine, `toggle` a switch in state, `media` controls, `directions`.

```cue
{
	id: "dial"
	component: "Dial"
	value: {path: "/v/lux"}
	unit: "lux"
	min: 0
	max: 200
	range: {low: {path: "/state/dark"}, high: {path: "/state/bright"}, labels: ["On", "Off"], drag: true}
}
```

## Routines inside an app

`app.cue` can run routines while the app is open, with params read from state:

```cue
routines: "by-light": {while: "auto", with: {dark: "/state/dark", bright: "/state/bright"}}
```

That runs `routines/by-light.cue` while the `auto` switch is on. Turning the switch on asks once for what the routine acts on; turning it off, or leaving the app, ends it. Nothing keeps running with the app closed.

## Widgets

A widget is the same idea in a box on home: `widgets/<name>.cue` with a `view`, the `live` values it reads (`time`, `battery`, `calendar`, `music`, `catchup`), an optional `full` view that opens on tap, and a `size` on the four-column grid. `home.cue` places it with `{widget: "<name>", size: [4, 1]}`.

```cue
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

Every part, action and live value is in [`GUIDE.md`](../launcher/app/src/main/assets/boldly/GUIDE.md#full-screen-apps).

## Any answer as a widget

Run any capability that reads, from What Boldly can do, the Playground or a plugin, and its answer opens in the view that fits its shape: a list, a chart over time, rings, bars, one big number, a place. Pick another view if you like, then **Add to home as …** puts that view on home as a widget that reads again by itself while home is on screen. It's a file like any other:

```cue
// widgets/space.cue
title: "Space picture of the day"
reading: {
	call: "space.today"   // a plugin's read
	with: {}
	view: ""              // let the answer's shape decide
	every: "2h"
}
```

Hold the widget for its other views and **Read it now**. `view` can also be a whole view of its own with the answer at `/reading`, so any part can draw it.

### Rings

**Rings** draws any list as dots round a centre: who's around by steps away, Bluetooth by signal, trains by minutes. What sets the distance, colour and label are its props, so the same part fits each list:

```cue
{id: "r", component: "Rings", items: {path: "/trains"}, ring: "minutes", near: 0, far: 30, colour: "line", label: "to"}
```

## Pages beside home

Swipe right on home for the page to its left, the way many launchers have one. Each page is `pages/<name>.cue`, and `home.cue` says where they sit, up to three a side:

```cue
// home.cue
pages: {left: ["left"]}

// pages/left.cue
items: [
	{search: "web"},
	{widget: "space", rows: 4},
	{widget: "trains", rows: 4},
	{android: "@weather"},   // the weather app's own widget
]
```

A page holds a search box, Boldly's widgets, other apps' widgets, rows of apps and plain text. Hold any block and drag it to move it, or use Move up and Move down; **Add a widget** sits at the bottom of every page.
