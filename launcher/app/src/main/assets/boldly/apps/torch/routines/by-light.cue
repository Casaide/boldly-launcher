// Torch by light, in Subroutine. Shown in Boldly as:
//   title "Torch by light" › takes dark, bright › when sensors.light as light
//   › flow.if $light.lux < $dark for 2s once { torch.on }
//   › flow.if $light.lux > $bright for 2s once { torch.off }
// It runs on each light reading while the app's Automatic switch is on.
// The gap between dark and bright stops flicker; for 2s waits until the
// light has stayed that way; once acts when it turns true, not again until
// it has cleared.
name:  "by-light"
title: "Torch by light"
start: when: {event: "sensors.light", as: "light"}
params: {dark: number, bright: number}
steps: [
	{if: {value: "$light.lux", op: "<", than: "$dark"}, for: "2s", once: true, then: [{call: "torch.on"}]},
	{if: {value: "$light.lux", op: ">", than: "$bright"}, for: "2s", once: true, then: [{call: "torch.off"}]},
]
