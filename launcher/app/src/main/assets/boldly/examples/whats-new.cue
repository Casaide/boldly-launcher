// The ten newest films and episodes, and how many there are.
name:  "whats-new"
title: "What's new"
steps: [
	{call: "media.latest", with: limit: 10, as: "new"},
	{call: "list.count", with: in: "$new.media", as: "count"},
]
