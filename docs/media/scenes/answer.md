Here's a work setup: a darker, calmer look, your work apps up top, a page to the left with search and your day, and a Focus button that turns the sound off.

<!-- boldly:file theme.cue -->
```cue
background: "lines/horizon-sea"
morning: "strands/calm"
paper: "#F7F5F0"
ink: "#1A2444"
accent: "#5BC0EB"
drift: "gentle"
look: "dark"
dark: {background: "lines/horizon-sea", morning: "lines/horizon-sea"}
icons: "ring"
motion: {install: "burst", morning: "gentle", unlock: "none"}
```

<!-- boldly:file widgets/work.cue -->
```cue
title: "Work"
size: [4, 1]
live: ["time"]
view: {
	root: "c"
	components: [
		{id: "c", component: "Column", children: ["t", "r"]},
		{id: "t", component: "Text", style: "label", text: "{/time/day}, {/time/date}"},
		{id: "r", component: "Row", align: "between", children: ["a1", "a2", "a3", "a4"]},
		{id: "a1", component: "App", app: "org.mozilla.firefox"},
		{id: "a2", component: "App", app: "@messages"},
		{id: "a3", component: "App", app: "@phone"},
		{id: "a4", component: "App", app: "@camera"},
	]
}
```

<!-- boldly:file routines/focus.cue -->
```subroutine
title "Focus"
volume.set level: 0
flow.give "Sound off. Back to it."
```

<!-- boldly:file pages/work.cue -->
```cue
items: [
	{search: "web"},
	{widget: "today"},
	{widget: "music"},
]
```

<!-- boldly:file home.cue -->
```cue
clock: {show: true, hours: 24}
date: true
catchup: false
pages: {left: ["work"]}
items: [
	{widget: "work", size: [4, 1]},
	{view: "videos"},
	{view: "codes"},
	{routine: "focus"},
	{files: "Documents"},
]
```
