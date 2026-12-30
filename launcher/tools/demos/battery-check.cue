// How much battery is left, as a notice.
name:  "battery-check"
title: "Battery check"
steps: [
	{call: "battery.get", as: "b"},
	{call: "notice.tell", with: title: "${b.level}% left"},
]
