title: "Trains"
view: {
	root: "c"
	components: [
		{id: "c", component: "Column", children: ["t", "r"]},
		{id: "t", component: "Text", style: "label", text: "Trains from Central"},
		{id: "r", component: "Rings", items: {path: "/trains"}, ring: "minutes", near: 0, far: 30, colour: "line", label: "to", caption: "Nearer the middle: leaving sooner"},
	]
	data: {
		trains: [
			{to: "Airport", minutes: 3, line: "red"},
			{to: "Harbour", minutes: 7, line: "blue"},
			{to: "Old town", minutes: 12, line: "red"},
			{to: "Park", minutes: 18, line: "green"},
			{to: "Hills", minutes: 26, line: "blue"},
		]
	}
}
