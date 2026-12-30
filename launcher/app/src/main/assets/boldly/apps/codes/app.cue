// Codes: your saved cards, tickets and QR codes, to show at a till or a gate.
// An example Boldly app made only of files: everything it does is a code.*
// capability, so a routine, Terminal or your agent can do the same.
// What a code says is never in these files: codes stay in Boldly's own
// storage on the phone, and code.list gives names and kinds only.
// Save one: Scan a code, From a picture, or share a screenshot to Boldly
// ("Save code"). Tap one to show it full screen and bright.
title: "Codes"
glyph: "qr"
start: "main"
live: {
	codes: {read: "code.list", every: 2000}
}
values: {
	codes: {from: "codes", do: "field", path: "codes"}
	count: {from: "codes", do: "field", path: "count"}
}
screens: {
	main: {
		title: "Codes"
		uses: ["codes"]
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", gap: 14, children: ["none", "away", "grid", "add"]},
				// Nothing saved yet: say what to do next.
				{id: "none", component: "Card", warm: true, hide: {path: "/v/codes"}, gap: 8, children: ["n-t", "n-s"]},
				{id: "n-t", component: "Text", style: "title", text: "Keep your cards and tickets here"},
				{id: "n-s", component: "Text", style: "small", text: "Scan a loyalty card, a ticket or any QR code, or share a screenshot of one to Boldly. Tap it later to show it at the till, bright and sharp."},
				{id: "away", component: "Text", style: "small", text: "{/state/away/codes}", show: {path: "/state/away/codes"}},
				{id: "grid", component: "Shelf", columns: 2, show: {path: "/v/codes"}, children: {path: "/v/codes", componentId: "c"}},
				{
					id: "c"
					component: "Tile"
					title: "{name}"
					mark: "{mark}"
					hue: "{colour}"
					reading: "{line}"
					action: {event: {name: "run", context: {name: "code.show", with: {code: "{id}"}}}}
				},
				{id: "add", component: "Row", even: true, children: ["scan", "pick"]},
				{id: "scan", component: "Button", label: "Scan a code", action: {event: {name: "run", context: {name: "code.scan"}}}},
				{id: "pick", component: "Button", label: "From a picture", action: {event: {name: "run", context: {name: "code.pick"}}}},
			]
		}
	}
}
