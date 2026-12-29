// Every film, A to Z. Tap one to play it, from where you left off.
title: "Films"
uses: ["films"]
view: {
	root: "root"
	components: [
		{id: "root", component: "Column", gap: 12, children: ["n", "away", "grid"]},
		{id: "n", component: "Text", style: "small", text: "{/v/filmCount} films"},
		{id: "away", component: "Text", style: "small", text: "{/state/away/films}", show: {path: "/state/away/films"}},
		{id: "grid", component: "Shelf", columns: 3, children: {path: "/v/films", componentId: "f"}},
		{
			id: "f"
			component: "Poster"
			fill: true
			image: "{poster}"
			title: "{title}"
			line: "{line}"
			progress: {path: "progress"}
			action: {event: {name: "run", context: {name: "media.play", with: {id: "{id}", title: "{title}"}}}}
		},
	]
}
