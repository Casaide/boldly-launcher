// The Wi-Fi link's signal, and how much it flickers.
// Parts are listed flat with ids; "root" is drawn first. {/v/x} shows value x, {/state/x} a switch.
title: "Wi-Fi"
uses: ["wifi"]
tabs: [
	{
		label: "Signal"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["d", "n", "c"], gap: 14},
				{id: "d", component: "Dial", value: {path: "/v/rssi"}, unit: "dBm", min: -100, max: -30},
				{id: "n", component: "Text", text: "{/v/ssid}", style: "title"},
				{id: "c", component: "Chart", value: {path: "/v/rssi"}, seconds: 30, min: -100, max: -30},
			]
		}
	},
	{
		label: "Stir"
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", children: ["d", "s"], gap: 14},
				{id: "d", component: "Dial", value: {path: "/v/stir"}, unit: "dB", min: 0, max: 10},
				{
					id: "s"
					component: "Text"
					text: "How much the signal flickers. People moving between you and the router stir it."
					style: "small"
				},
			]
		}
	},
]
