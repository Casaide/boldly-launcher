title: "Battery"
size: [2, 1]
live: ["battery"]
tap: "@settings"
view: {
	root: "b"
	components: [
		{id: "b", component: "Column", children: ["pc", "bar"]},
		{
			id: "pc"
			component: "Text"
			style: "big"
			text: "{/battery/percent}%"
		},
		{
			id: "bar"
			component: "Bar"
			value: {path: "/battery/level"}
		},
	]
}
