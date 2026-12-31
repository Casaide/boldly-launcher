// A plugin: the BBC as two short lists, nothing else. Feeds need no
// sign-in and no web page. Copy this folder to plugins/ in your Boldly
// folder and change it: more feeds, words to keep (only) or drop (skip).
name:  "bbc"
title: "BBC News"
// Stories' pictures come from here; the feed names the small size.
hosts: ["ichef.bbci.co.uk"]
pictures: {
	swap: ["/standard/240/", "/standard/800/"]
}
reads: {
	tech: {
		title: "BBC tech and science"
		feed: [
			"https://feeds.bbci.co.uk/news/technology/rss.xml",
			"https://feeds.bbci.co.uk/news/science_and_environment/rss.xml",
		]
		// Live pages and quizzes aren't stories.
		skip: ["/live/", "Quiz", "Watch:"]
		max: 15
	}
	top: {
		title: "BBC top stories"
		feed: ["https://feeds.bbci.co.uk/news/rss.xml"]
		skip: ["/live/", "/sport/"]
		max: 10
	}
}
