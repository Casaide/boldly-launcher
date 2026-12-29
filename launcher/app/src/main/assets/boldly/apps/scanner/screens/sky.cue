// Satellites overhead, from the GPS chip.
// Parts are listed flat with ids; "root" is drawn first. {/v/x} shows value x, {/state/x} a switch.
title: "Satellites"
uses: ["sky"]
view: {
	root: "root"
	components: [
		{id: "root", component: "Column", children: ["r", "n"], gap: 14},
		{id: "r", component: "Radar", items: {path: "/v/sky"}, sky: true},
		{
			id: "n"
			component: "Text"
			text: "Each dot is a satellite; the centre is straight up. Bright dots are heard clearly. Works best outside."
			style: "small"
		},
	]
}
