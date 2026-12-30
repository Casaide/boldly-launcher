// What holding an empty spot on home shows. Apps and Open a file are the
// round tiles at the top. An item with its own items is a group: it opens
// in place, with a way back. Up to 8 items in each.
items: [
	{app: "@agent"},
	{do: "open-file"},
	{app: "@terminal"},
	{label: "Codes", read: "code.list", path: "codes",
		each: {label: "{name}", line: "{line}", mark: "{mark}", hue: "{colour}", run: "code.show", with: {code: "{id}"}},
		empty: {label: "Scan a code", run: "code.scan"}},
	{menu: "Add", icon: "plus", items: [
		{do: "add-widget"},
		{do: "add-folder"},
		{do: "make"},
	]},
	{menu: "Background and look", icon: "look", items: [
		{do: "look"},
	]},
	{menu: "Your home", icon: "home", items: [
		{do: "your-files"},
		{do: "capabilities"},
		{do: "link"},
		{do: "share-setup"},
		{do: "edit-menu"},
	]},
	{do: "undo"},
]
apps: {}
dev: true
