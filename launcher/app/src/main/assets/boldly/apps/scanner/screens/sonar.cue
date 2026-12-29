// Chirps from the speaker and times the echo.
// Parts are listed flat with ids; "root" is drawn first. {/v/x} shows value x, {/state/x} a switch.
title: "Sonar"
uses: ["echo"]
view: {
	root: "root"
	components: [
		{id: "root", component: "Column", children: ["d", "s"], gap: 14},
		{id: "d", component: "Dial", value: {path: "/v/echo"}, unit: "m", min: 0, max: 5},
		{
			id: "s"
			component: "Text"
			text: "Plays short chirps and listens for the echo. Point the bottom of the phone at a wall about a metre away, in a quiet room. Still being tuned."
			style: "small"
		},
	]
}
