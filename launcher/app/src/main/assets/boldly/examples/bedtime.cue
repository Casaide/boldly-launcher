// Winding down: quiet, torch off, alarm for the morning.
name:  "bedtime"
title: "Bedtime"
params: {}
steps: [
	{call: "volume.set", with: {level: 15}, title: "Set the volume to 15%"},
	{call: "torch.off", title: "Turn the torch off"},
	{call: "alarm.set", with: {hour: 7, minute: 0, label: "Morning"}, title: "Set an alarm for 7:00"},
]
