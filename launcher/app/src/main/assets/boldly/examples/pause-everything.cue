// Pause whatever is playing, in every room.
name:  "pause-everything"
title: "Pause everything"
steps: [
	{call: "session.list", as: "sessions"},
	{call: "list.where", with: {in: "$sessions.sessions", field: "state", op: "=", value: "playing"}, as: "playing"},
	{each: "$playing.items", as: "s", do: [
		{call: "session.pause", with: id: "$s.id"},
	]},
]
