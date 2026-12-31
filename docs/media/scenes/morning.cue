title: "Morning"
size: [4, 2]
live: ["time"]
view: {
	root: "c"
	components: [
		{id: "c", component: "Column", children: ["t", "r"]},
		{id: "t", component: "Text", style: "label", text: "{/time/day} morning"},
		{id: "r", component: "Row", align: "between", children: ["a1", "a2", "a3", "a4"]},
		{id: "a1", component: "App", app: "@camera"},
		{id: "a2", component: "App", app: "org.mozilla.firefox"},
		{id: "a3", component: "App", app: "@messages"},
		{id: "a4", component: "App", app: "@phone"},
	]
}
