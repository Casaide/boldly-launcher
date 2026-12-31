// A plugin for a website: Asana, through its own site, signed in as you.
// No API key: Boldly keeps a hidden page on app.asana.com, and asana.js
// answers each read and act from inside it, with your sign-in.
name:    "asana"
title:   "Asana"
site:    "https://app.asana.com"
open:    "https://app.asana.com/0/home"
// The full site, not the mobile one that pushes the app.
desktop: true
script:  "asana.js"
reads: {
	mine: title: "My tasks in Asana"
}
acts: {
	done: {
		title: "Tick off a task in Asana"
		params: task: string
	}
}
