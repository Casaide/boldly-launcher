title: "Battery"
size: [2, 1]
live: ["battery"]
tap: "@settings"
view: {
	root: "b"
	components: [
		{id: "b", component: "Column", children: ["top", "bar"]},
		{id: "top", component: "Row", align: "between", children: ["what", "pc"]},
		{
			id: "what"
			component: "Text"
			style: "small"
			text: {path: "/battery/says"}
		},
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
