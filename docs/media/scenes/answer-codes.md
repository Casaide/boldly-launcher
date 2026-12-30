Here's your hold menu with your cards in it: hold home, tap Codes, tap a card to show it.

<!-- boldly:file menu.cue -->
```cue
items: [
	{app: "@agent"},
	{
		label: "Codes"
		read: "code.list"
		path: "codes"
		each: {label: "{name}", line: "{line}", mark: "{mark}", hue: "{colour}", run: "code.show", with: {code: "{id}"}}
		empty: {label: "Scan a code", run: "code.scan"}
	},
	{do: "open-file"},
	{app: "@terminal"},
	{do: "look"},
	{do: "add-widget"},
	{do: "undo"},
]
```
