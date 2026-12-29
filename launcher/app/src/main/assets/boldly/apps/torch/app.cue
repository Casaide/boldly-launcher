// Torch by light: an example Boldly app. It turns the torch on when the room
// gets dark and off when it gets bright again.
// live watches the light sensor, values turns it into lux, the screen shows it,
// and routines/by-light.cue (Subroutine) does the turning on and off.
// routines: by-light runs while the Automatic switch is on, with the two levels
// from state; turning Automatic on asks once for the torch, turning it off or
// leaving the app ends it. Copy this folder to make your own.
title: "Torch by light"
glyph: "torch"
start: "main"
state: {auto: false, awake: false, dark: 10, bright: 40}
live: {
	light: {watch: "sensors", with: {sensors: "light", hz: 5}}
	torch: {read: "torch.get", every: 1000}
}
values: {
	lux: {from: "light", do: "last", of: "light"}
	on: {from: "torch", do: "field", path: "on"}
}
routines: {
	"by-light": {while: "auto", with: {dark: "/state/dark", bright: "/state/bright"}}
}
screens: {
	main: {
		title: "Torch by light"
		uses: ["light", "torch"]
		view: {
			root: "root"
			components: [
				{id: "root", component: "Column", gap: 14, children: ["card", "dial", "auto", "how", "row", "awake"]},
				{id: "card", component: "Card", warm: true, children: ["state-on", "state-off", "lux"]},
				{id: "state-on", component: "Text", style: "huge", text: "Torch on", show: {path: "/v/on"}},
				{id: "state-off", component: "Text", style: "huge", text: "Torch off", hide: {path: "/v/on"}},
				{id: "lux", component: "Text", style: "small", text: "The room is at {/v/lux} lux"},
				{
					id: "dial"
					component: "Dial"
					value: {path: "/v/lux"}
					unit: "lux"
					min: 0
					max: 200
					scale: "sqrt"
					range: {low: {path: "/state/dark"}, high: {path: "/state/bright"}, labels: ["On", "Off"], drag: true}
				},
				{
					id: "auto"
					component: "Button"
					label: "Automatic"
					on: {path: "/state/auto"}
					action: {event: {name: "toggle", context: {key: "auto"}}}
				},
				{
					id: "how"
					component: "Text"
					style: "small"
					text: "When Automatic is on, the torch comes on below {/state/dark} lux and goes off above {/state/bright} lux, once the light has stayed that way for 2 seconds. Drag the marks on the dial to change the levels. It works while this app is open; Keep screen on stops the phone sleeping."
				},
				{id: "row", component: "Row", even: true, children: ["on", "off"]},
				{id: "on", component: "Button", label: "Torch on", action: {event: {name: "run", context: {name: "torch.on"}}}},
				{id: "off", component: "Button", label: "Torch off", action: {event: {name: "run", context: {name: "torch.off"}}}},
				{
					id: "awake"
					component: "Button"
					label: "Keep screen on"
					on: {path: "/state/awake"}
					action: {
						event: {
							name: "toggle"
							context: {key: "awake", on: {name: "screen.awake", with: {on: true}}, off: {name: "screen.awake", with: {on: false}}}
						}
					}
				},
			]
		}
	}
}
