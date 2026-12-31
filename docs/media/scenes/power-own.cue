title: "Power, my way"
reading: {
	call: "power.history"
	with: {}
	view: {
		root: "c"
		components: [
			{id: "c", component: "Column", children: ["t", "p"]},
			{id: "t", component: "Text", style: "label", text: "House power"},
			{id: "p", component: "Picture", value: {path: "/reading"}, as: "chart", field: "watts", unit: "W"},
		]
	}
	every: "15m"
}
