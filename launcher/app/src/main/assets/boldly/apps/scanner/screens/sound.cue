// The microphone: loudness, the strongest note, 48 bands. Sound never leaves the phone.
// Parts are listed flat with ids; "root" is drawn first. {/v/x} shows value x, {/state/x} a switch.
title: "Sound"
uses: ["mic"]
tabs: [
	{
		label: "Loudness"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["d", "c"], gap: 14},
				{id: "d", component: "Dial", value: {path: "/v/loud"}, unit: "dBFS", min: -90, max: 0},
				{id: "c", component: "Chart", value: {path: "/v/loud"}, seconds: 10, min: -90, max: 0},
			]
		}
	},
	{
		label: "Pitch"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["card", "c"], gap: 14},
				{id: "card", component: "Card", warm: true, children: ["n", "hz"]},
				{id: "n", component: "Text", text: "{/v/note}", style: "huge"},
				{id: "hz", component: "Text", text: "{/v/pitch} Hz", style: "small"},
				{id: "c", component: "Chart", value: {path: "/v/pitch"}, seconds: 10, min: 0},
			]
		}
	},
	{
		label: "Bands"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["b", "card"], gap: 14},
				{id: "b", component: "Bars", values: {path: "/v/bands"}},
				{id: "card", component: "Card", children: ["l", "n"]},
				{id: "l", component: "Text", text: "Strongest note", style: "label"},
				{id: "n", component: "Text", text: "{/v/note} · {/v/pitch} Hz", style: "title"},
			]
		}
	},
]
