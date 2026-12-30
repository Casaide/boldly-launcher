// Every hour, check the arrays; a task once when any is not ok.
name:  "arrays-down"
title: "An array is in trouble"
start: every: "1h"
steps: [
	{call: "array.list", as: "arrays"},
	{call: "list.where", with: {in: "$arrays.checks", field: "status", op: "!=", value: "ok"}, as: "down"},
	{if: {value: "$down.items", op: "notEmpty"}, once: "$down.items", then: [
		{call: "task.create", with: {list: "House", title: "An array on the server needs a look"}},
	]},
]
