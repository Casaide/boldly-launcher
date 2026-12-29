// The light sensor, in lux.
// Parts are listed flat with ids; "root" is drawn first. {/v/x} shows value x, {/state/x} a switch.
title: "Light"
uses: ["light"]
view: {
	root: "root"
	components: [
		{id: "root", component: "Column", children: ["d", "c", "s"], gap: 14},
		{id: "d", component: "Dial", value: {path: "/v/lux"}, unit: "lux", min: 0, max: 2000},
		{id: "c", component: "Chart", value: {path: "/v/lux"}, seconds: 20, min: 0},
		{id: "s", component: "Text", text: "Indoors is 100 to 500 lux. A bright day outside is over 10,000.", style: "small"},
	]
}
