// Drives with a problem, and a task on the House list for each.
name:  "drives-trouble"
title: "Drives that need a look"
steps: [
	{call: "disk.list", as: "drives"},
	{call: "list.where", with: {in: "$drives.checks", field: "status", op: "!=", value: "ok"}, as: "trouble"},
	{each: "$trouble.items", as: "drive", do: [
		{call: "task.create", with: {list: "House", title: "Look at ${drive.name}: ${drive.summary}"}},
	]},
]
