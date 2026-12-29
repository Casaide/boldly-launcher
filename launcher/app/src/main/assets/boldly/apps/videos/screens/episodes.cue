// One series' episodes, in order. Tap one to play it.
title: "Episodes"
uses: ["episodes"]
view: {
	root: "root"
	components: [
		{id: "root", component: "Column", gap: 12, children: ["t", "away", "grid"]},
		{id: "t", component: "Text", style: "big", text: "{/state/show/title}"},
		{id: "away", component: "Text", style: "small", text: "{/state/away/episodes}", show: {path: "/state/away/episodes"}},
		{id: "grid", component: "Shelf", columns: 2, children: {path: "/v/episodes", componentId: "e"}},
		{
			id: "e"
			component: "Poster"
			fill: true
			shape: "wide"
			image: "{still}"
			title: "{label} · {title}"
			line: "{length}"
			progress: {path: "progress"}
			action: {event: {name: "run", context: {name: "media.play", with: {id: "{id}", title: "{title}"}}}}
		},
	]
}
