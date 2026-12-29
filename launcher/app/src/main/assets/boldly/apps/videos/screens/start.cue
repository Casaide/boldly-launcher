// Carry on watching, what's new, then all films and all series.
// Parts are listed flat with ids; "root" is drawn first. {/v/x} shows value x.
title: "Videos"
uses: ["link", "carry", "new"]
view: {
	root: "root"
	components: [
		{id: "root", component: "Column", gap: 16, children: ["unlinked", "trouble", "away-box", "carry-l", "carry", "new-l", "new", "more"]},
		{id: "unlinked", component: "Card", warm: true, hide: {path: "/v/linked"}, children: ["u-t", "u-s", "u-b"], gap: 8},
		{id: "u-t", component: "Text", style: "title", text: "Your films and series"},
		{id: "u-s", component: "Text", style: "small", text: "Link this phone to your Jellyfin to watch them here. The address and sign-in stay on this phone."},
		{id: "u-b", component: "Button", label: "Link Jellyfin", action: {event: {name: "run", context: {name: "media.link"}}}},
		// What went wrong with the link, said plainly.
		{id: "trouble", component: "Text", style: "small", text: "{/v/trouble}", show: {path: "/v/trouble"}},
		// Troubles only once linked: before that the card above says what to do.
		{id: "away-box", component: "Column", show: {path: "/v/linked"}, children: ["away"]},
		{id: "away", component: "Text", style: "small", text: "{/state/away/carry}", show: {path: "/state/away/carry"}},
		{id: "carry-l", component: "Text", style: "label", text: "Carry on watching", show: {path: "/v/carry"}},
		{id: "carry", component: "Shelf", show: {path: "/v/carry"}, children: {path: "/v/carry", componentId: "c"}},
		{
			id: "c"
			component: "Poster"
			shape: "wide"
			image: "{still}"
			title: "{heading}"
			line: "{line}"
			progress: {path: "progress"}
			action: {event: {name: "run", context: {name: "media.play", with: {id: "{id}", title: "{heading}"}}}}
		},
		{id: "new-l", component: "Text", style: "label", text: "New", show: {path: "/v/new"}},
		{id: "new", component: "Shelf", show: {path: "/v/new"}, children: {path: "/v/new", componentId: "n"}},
		{
			id: "n"
			component: "Poster"
			image: "{poster}"
			title: "{heading}"
			line: "{label}"
			action: {event: {name: "run", context: {name: "media.play", with: {id: "{id}", title: "{heading}"}}}}
		},
		{id: "more", component: "Row", even: true, show: {path: "/v/linked"}, children: ["t-films", "t-series"]},
		{
			id: "t-films"
			component: "Tile"
			title: "Films"
			mark: "▶"
			hue: "#E0603A"
			reading: "Every film, A to Z"
			action: {event: {name: "go", context: {screen: "films", tab: 0}}}
		},
		{
			id: "t-series"
			component: "Tile"
			title: "Series"
			mark: "▦"
			hue: "#7B5CE6"
			reading: "Every series, A to Z"
			action: {event: {name: "go", context: {screen: "series", tab: 0}}}
		},
	]
}
