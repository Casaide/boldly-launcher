// Bluetooth things nearby; tap one to find it.
// Parts are listed flat with ids; "root" is drawn first. {/v/x} shows value x, {/state/x} a switch.
title: "Bluetooth"
uses: ["bt"]
tabs: [
	{
		label: "Around"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["n", "list"], gap: 12},
				{id: "n", component: "Text", text: "{/v/count} things nearby", style: "small"},
				{id: "list", component: "List", children: {path: "/v/devices", componentId: "row", max: 16}, gap: 8},
				{
					id: "row"
					component: "Card"
					children: ["rn", "rd"]
					gap: 2
					action: {event: {name: "set", context: {key: "target", to: {path: "address"}, then: "find"}}}
				},
				{id: "rn", component: "Text", text: "{name}", style: "title"},
				{id: "rd", component: "Text", text: "about {metres} m · {rssi} dBm · tap to find", style: "small"},
			]
		}
	},
	{
		label: "Map"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["r", "s"], gap: 12},
				{id: "r", component: "Radar", items: {path: "/v/devices"}, target: {path: "/state/target"}, range: 15},
				{
					id: "s"
					component: "Text"
					text: "Rings every 5 metres. Distances are rough guesses from signal strength."
					style: "small"
				},
			]
		}
	},
]
