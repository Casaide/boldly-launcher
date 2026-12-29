// Every series, A to Z. Tap one for its episodes.
title: "Series"
uses: ["series"]
view: {
	root: "root"
	components: [
		{id: "root", component: "Column", gap: 12, children: ["n", "away", "grid"]},
		{id: "n", component: "Text", style: "small", text: "{/v/seriesCount} series"},
		{id: "away", component: "Text", style: "small", text: "{/state/away/series}", show: {path: "/state/away/series"}},
		{id: "grid", component: "Shelf", columns: 3, children: {path: "/v/series", componentId: "s"}},
		{
			id: "s"
			component: "Poster"
			fill: true
			image: "{poster}"
			title: "{title}"
			line: "{label}"
			action: {event: {name: "set", context: {key: "show", to: {path: ""}, then: "episodes"}}}
		},
	]
}
