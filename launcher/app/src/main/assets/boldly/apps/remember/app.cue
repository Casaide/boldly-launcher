// Remember: what people said, kept past catch-up's three days so you can ask
// "what did the plumber say about the boiler?" and see their message.
// An example Boldly app made only of files: everything it does is a memory.*
// capability, so a routine, Terminal or your agent can do the same.
// Memory is off until you turn it on (Ask, then Turn on). It keeps only
// messages that hold a price, a day or time, a promise, a phone number or an
// address, on this phone. How long: `remember` (days) in catchup.cue.
title: "Remember"
glyph: "list"
start: "main"
live: {
	kept: {read: "memory.list", every: 5000}
}
values: {
	on: {from: "kept", do: "field", path: "on"}
	kept: {from: "kept", do: "field", path: "kept"}
	count: {from: "kept", do: "field", path: "count"}
}
screens: {
	main: {
		title: "Remember"
		uses: ["kept"]
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", gap: 14, children: ["off", "none", "list", "ask"]},
				// Off: say what it does before anything is kept.
				{id: "off", component: "Card", warm: true, hide: {path: "/v/on"}, gap: 8, children: ["o-t", "o-s"]},
				{id: "o-t", component: "Text", style: "title", text: "Remember what people said"},
				{id: "o-s", component: "Text", style: "small", text: "Keeps messages that hold a price, a time, a promise, a number or an address, on this phone only, so you can ask about them months later."},
				{id: "none", component: "Text", style: "small", show: {path: "/v/on"}, hide: {path: "/v/kept"}, text: "Nothing kept yet. Messages with a price, a time or a promise will show here."},
				{id: "list", component: "Shelf", columns: 1, show: {path: "/v/kept"}, children: {path: "/v/kept", componentId: "k"}},
				{
					id: "k"
					component: "Tile"
					title: "{who}"
					mark: "{mark}"
					reading: "{line}"
					action: {event: {name: "run", context: {name: "memory.ask", with: {words: "{who}"}}}}
				},
				{id: "ask", component: "Button", label: "Ask what someone said", action: {event: {name: "run", context: {name: "memory.ask"}}}},
			]
		}
	}
}
