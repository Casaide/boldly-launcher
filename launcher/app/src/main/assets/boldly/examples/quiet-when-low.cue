// Saves battery: when it's low, turns the music down.
name:  "quiet-when-low"
title: "Quieter when the battery is low"
params: {}
steps: [
	{call: "battery.get", as: "battery", title: "Battery"},
	{
		if: {value: "$battery.level", op: "<", than: 20}
		title: "If the battery is below 20%"
		then: [{call: "volume.set", with: {level: 30}, title: "Set the volume to 30%"}]
	},
]
