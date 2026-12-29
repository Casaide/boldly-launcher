// Warmer or colder towards the thing picked in Bluetooth.
// Parts are listed flat with ids; "root" is drawn first. {/v/x} shows value x, {/state/x} a switch.
title: "Find"
uses: ["bt"]
view: {
	root: "root"
	components: [
		{id: "root", component: "Column", children: ["none", "card", "m", "row"], gap: 14},
		{id: "none", component: "Card", hide: {path: "/state/target"}, children: ["nt", "nb"]},
		{id: "nt", component: "Text", text: "Pick something to find from the Bluetooth list.", style: "body"},
		{
			id: "nb"
			component: "Button"
			label: "Show what's nearby"
			action: {event: {name: "go", context: {screen: "bluetooth", tab: 0}}}
		},
		{id: "card", component: "Card", warm: true, show: {path: "/v/tracked"}, children: ["w", "d"]},
		{id: "w", component: "Text", text: "{/v/tracked/warmer}", style: "huge"},
		{id: "d", component: "Text", text: "{/v/tracked/name} · about {/v/tracked/metres} m", style: "small"},
		{id: "m", component: "Meter", show: {path: "/v/tracked"}, value: {path: "/v/tracked/near"}},
		{id: "row", component: "Row", show: {path: "/v/tracked"}, even: true, children: ["b"]},
		{
			id: "b"
			component: "Button"
			label: "Beep when hot"
			on: {path: "/state/beep"}
			action: {event: {name: "toggle", context: {key: "beep"}}}
		},
	]
}
effects: [
	{"if": "/state/beep", click: true, rate: {path: "/v/tracked/rssi"}, min: -90, max: -40},
]
