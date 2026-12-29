// Catch-up as a widget: who wrote, from the phone's notifications (read on
// the phone only). The same catch-up shows as a line under the clock; turn
// that off with `catchup: false` in home.cue and use this instead, or both.
// A tap opens catch-up, where each person has Reply, Open, Later and Clear.
title: "Catch up"
size: [4, 2]
live: ["catchup"]
tap: "catchup"
view: {
	root: "top"
	components: [
		{id: "top", component: "Column", children: ["says", "people", "allow"]},
		{
			id: "says"
			component: "Text"
			style: "title"
			text: {path: "/catchup/says"}
		},
		{
			id: "people"
			component: "List"
			children: {componentId: "row", path: "/catchup/people"}
			hide: {path: "/catchup/empty"}
		},
		{id: "row", component: "Text", style: "small", text: "{who} · {last}"},
		{
			id: "allow"
			component: "Text"
			style: "small"
			text: "Tap to see who wrote, on this phone only"
			hide: {path: "/catchup/access"}
		},
	]
}
