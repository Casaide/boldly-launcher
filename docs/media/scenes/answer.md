Here's a strip with the time and the battery, and a coin to toss.

<!-- boldly:file widgets/glance.cue -->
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
	{widget: "glance", size: [4, 1]},
	{routine: "coin"},
	{files: "Documents"},
]
```
