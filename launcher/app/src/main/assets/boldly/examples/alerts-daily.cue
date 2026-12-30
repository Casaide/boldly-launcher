// Once a day, if the server has alerts, a task to look at them.
name:  "alerts-daily"
title: "Alerts, once a day"
start: every: "1d"
steps: [
	{call: "alert.list", as: "alerts"},
	{if: {value: "$alerts.alerts", op: "notEmpty"}, then: [
		{call: "task.create", with: {list: "House", title: "The server has alerts"}},
	]},
]
