// Magnetometer: field strength, a compass, and a metal finder that buzzes or clicks.
// Parts are listed flat with ids; "root" is drawn first. {/v/x} shows value x, {/state/x} a switch.
title: "Magnet"
uses: ["mag"]
tabs: [
	{
		label: "Field"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["d", "c", "note"], gap: 14},
				{id: "d", component: "Dial", value: {path: "/v/field"}, unit: "µT", min: 0, max: 120, mark: 48},
				{id: "c", component: "Chart", value: {path: "/v/field"}, seconds: 10, min: 0},
				{
					id: "note"
					component: "Text"
					text: "Earth's field is about 25 to 65 µT. Near metal or a magnet it jumps."
					style: "small"
				},
			]
		}
	},
	{
		label: "Compass"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["d", "t"], gap: 14},
				{
					id: "d"
					component: "Dial"
					value: {path: "/v/heading"}
					unit: "°"
					min: 0
					max: 360
					compass: true
					text: "{/v/heading}°"
				},
				{id: "t", component: "Text", text: "Tilt {/v/forward}° forward, {/v/side}° sideways", style: "small"},
			]
		}
	},
	{
		label: "Near metal"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["m", "big", "row", "c"], gap: 14},
				{id: "m", component: "Meter", value: {path: "/v/metal"}},
				{id: "big", component: "Text", text: "{/v/field} µT", style: "huge"},
				{id: "row", component: "Row", even: true, children: ["b1", "b2"]},
				{
					id: "b1"
					component: "Button"
					label: "Buzz near metal"
					on: {path: "/state/buzz"}
					action: {event: {name: "toggle", context: {key: "buzz"}}}
				},
				{
					id: "b2"
					component: "Button"
					label: "Click with field"
					on: {path: "/state/click"}
					action: {event: {name: "toggle", context: {key: "click"}}}
				},
				{id: "c", component: "Chart", value: {path: "/v/field"}, seconds: 10, min: 0},
			]
		}
	},
]
effects: [
	{"if": "/state/buzz", buzz: 25, rate: {path: "/v/field"}, min: 70, max: 250},
	{"if": "/state/click", click: true, rate: {path: "/v/field"}, min: 30, max: 250},
]
