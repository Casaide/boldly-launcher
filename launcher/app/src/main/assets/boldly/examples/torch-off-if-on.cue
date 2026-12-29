// The torch: off if it's on, on if it's off, said out loud in steps.
name:  "torch-off-if-on"
title: "Torch off if it's on"
params: {}
steps: [
	{call: "torch.get", as: "torch", title: "Is the torch on?"},
	{
		if: {value: "$torch.on", op: "==", than: true}
		title: "If the torch is on"
		then: [{call: "torch.off", title: "Turn the torch off"}]
		else: [{call: "torch.on", title: "Turn the torch on"}]
	},
]
