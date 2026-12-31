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

Any read's answer opens in a view that fits it: a list, a chart, rings, bars, a number, a place. **Add to home as …** puts that view on home, and it keeps itself fresh while home is showing:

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

Hold it for other views or **Read it now**. `view` can be a full view, with the answer at `/reading`.

### Rings

**Rings** draws a list as dots round a centre: people by steps away, Bluetooth by signal, trains by minutes. Props pick the distance, colour and label:

```cue
{id: "r", component: "Rings", items: {path: "/trains"}, ring: "minutes", near: 0, far: 30, colour: "line", label: "to"}
```

## Pages beside home

Swipe right on home for the page to its left. Each page is `pages/<name>.cue`; `home.cue` places them, up to three a side:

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

Pages hold search, widgets (Boldly's or other apps'), rows of apps and text. Hold a block to drag it.
