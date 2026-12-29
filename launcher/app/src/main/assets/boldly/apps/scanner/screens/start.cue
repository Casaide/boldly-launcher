// The picker: still tracking on top, a tile per instrument.
// Parts are listed flat with ids; "root" is drawn first. {/v/x} shows value x, {/state/x} a switch.
title: "What's around?"
uses: ["still"]
view: {
	root: "root"
	components: [
		{id: "root", component: "Column", children: ["still", "grid"], gap: 16},
		{id: "still", component: "Card", warm: true, children: ["still-l", "still-t", "still-s"]},
		{id: "still-l", component: "Text", text: "Still tracking", style: "label"},
		{id: "still-t", component: "Text", text: "{/v/heading}° · tilt {/v/forward}°", style: "big"},
		{
			id: "still-s"
			component: "Text"
			text: "Pick an instrument. Each one stops the moment you leave it."
			style: "small"
		},
		{
			id: "grid"
			component: "Grid"
			columns: 2
			children: ["t-magnet", "t-motion", "t-light", "t-sound", "t-sonar", "t-wifi", "t-bluetooth", "t-sky", "t-find"]
		},
		{
			id: "t-magnet"
			component: "Tile"
			title: "Magnet"
			mark: "M"
			hue: "#7C5CFF"
			reading: "{/v/field} µT"
			action: {event: {name: "go", context: {screen: "magnet", tab: 0}}}
			spark: {path: "/v/field"}
		},
		{
			id: "t-motion"
			component: "Tile"
			title: "Motion"
			mark: "↻"
			hue: "#3D7BFF"
			reading: "{/v/shake} m/s²"
			action: {event: {name: "go", context: {screen: "motion", tab: 0}}}
			spark: {path: "/v/shake"}
		},
		{
			id: "t-light"
			component: "Tile"
			title: "Light"
			mark: "☀"
			hue: "#F2A93B"
			reading: "{/v/lux} lux"
			action: {event: {name: "go", context: {screen: "light", tab: 0}}}
			spark: {path: "/v/lux"}
		},
		{
			id: "t-sound"
			component: "Tile"
			title: "Sound"
			mark: "♪"
			hue: "#FF7A59"
			reading: "Loudness, pitch, bands"
			action: {event: {name: "go", context: {screen: "sound", tab: 0}}}
		},
		{
			id: "t-sonar"
			component: "Tile"
			title: "Sonar"
			mark: "◎"
			hue: "#E0569B"
			reading: "Echoes, try it"
			action: {event: {name: "go", context: {screen: "sonar", tab: 0}}}
		},
		{
			id: "t-wifi"
			component: "Tile"
			title: "Wi-Fi"
			mark: "≈"
			hue: "#2BB3C0"
			reading: "Signal and flicker"
			action: {event: {name: "go", context: {screen: "wifi", tab: 0}}}
		},
		{
			id: "t-bluetooth"
			component: "Tile"
			title: "Bluetooth"
			mark: "ᛒ"
			hue: "#1F6CC4"
			reading: "Things nearby"
			action: {event: {name: "go", context: {screen: "bluetooth", tab: 0}}}
		},
		{
			id: "t-sky"
			component: "Tile"
			title: "Satellites"
			mark: "✦"
			hue: "#8A63D2"
			reading: "Sky overhead"
			action: {event: {name: "go", context: {screen: "sky", tab: 0}}}
		},
		{
			id: "t-find"
			component: "Tile"
			title: "Find"
			mark: "⌖"
			hue: "#22A06B"
			reading: "Warmer, colder"
			action: {event: {name: "go", context: {screen: "find", tab: 0}}}
		},
	]
}
