// Is zalman busy? Its CPU now, and a word if it's over 75%.
name:  "cpu-busy"
title: "Is zalman busy?"
steps: [
	{call: "metric.get", with: name: "cpu", as: "cpu"},
	{if: {value: "$cpu.metric.value", op: ">", than: 75}, then: [
		{give: "busy"},
	], else: [
		{give: "fine"},
	]},
]
