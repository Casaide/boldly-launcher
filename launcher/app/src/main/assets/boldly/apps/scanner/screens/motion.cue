// Accelerometer and gyroscope: how hard it shakes, how fast it turns, a spirit level.
// Parts are listed flat with ids; "root" is drawn first. {/v/x} shows value x, {/state/x} a switch.
title: "Motion"
uses: ["motion"]
tabs: [
	{
		label: "Shake"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["d", "c", "hz"], gap: 14},
				{id: "d", component: "Dial", value: {path: "/v/shake"}, unit: "m/s²", min: 0, max: 20},
				{id: "c", component: "Chart", value: {path: "/v/shake"}, seconds: 10, min: 0},
				{id: "hz", component: "Text", text: "Shaking at about {/v/hz} Hz", style: "small"},
			]
		}
	},
	{
		label: "Turn"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["d", "c"], gap: 14},
				{id: "d", component: "Dial", value: {path: "/v/rate"}, unit: "°/s", min: 0, max: 720},
				{id: "c", component: "Chart", value: {path: "/v/rate"}, seconds: 10, min: 0},
			]
		}
	},
	{
		label: "Level"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["p", "r"], gap: 14},
				{id: "p", component: "Dial", value: {path: "/v/forward"}, unit: "° forward", min: -90, max: 90, mark: 0},
				{id: "r", component: "Dial", value: {path: "/v/side"}, unit: "° sideways", min: -90, max: 90, mark: 0},
			]
		}
	},
]
