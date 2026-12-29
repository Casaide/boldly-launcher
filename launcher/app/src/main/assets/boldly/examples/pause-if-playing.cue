// One tap to stop the music, and nothing if it isn't playing.
name:  "pause-if-playing"
title: "Pause the music if it's playing"
params: {}
steps: [
	{call: "media.now", as: "music", title: "What's playing"},
	{
		if: {value: "$music.playing", op: "==", than: true}
		title: "If music is playing"
		then: [{call: "media.toggle", title: "Pause it"}]
	},
]
