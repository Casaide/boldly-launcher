Here's a strip of the four apps you open first thing, and a coin to toss.

<!-- boldly:file widgets/morning.cue -->
```cue
title: "Morning"
size: [4, 2]
live: ["time"]
view: {
	root: "c"
	components: [
		{id: "c", component: "Column", children: ["t", "r"]},
		{id: "t", component: "Text", style: "label", text: "{/time/day} morning"},
		{id: "r", component: "Row", align: "between", children: ["a1", "a2", "a3", "a4"]},
		{id: "a1", component: "App", app: "@camera"},
		{id: "a2", component: "App", app: "org.mozilla.firefox"},
		{id: "a3", component: "App", app: "@messages"},
		{id: "a4", component: "App", app: "@phone"},
	]
}
```

<!-- boldly:file routines/coin.cue -->
```subroutine
title "Toss a coin"
side = rand.pick in: [heads, tails]
flow.give $side.value
```

<!-- boldly:file home.cue -->
```cue
clock: {show: true, hours: 24}
date: true
catchup: false
items: [
	{widget: "morning", size: [4, 2]},
	{routine: "coin"},
	{files: "Documents"},
]
```
