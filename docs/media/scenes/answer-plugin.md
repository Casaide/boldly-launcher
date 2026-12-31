Here's a plugin for NASA's picture of the day. It reads their public feed and nothing else, so it needs no sign-in.

<!-- boldly:file plugins/space/plugin.cue -->
```cue
name:  "space"
title: "Space pictures"
// The pictures come from here as well as the feed.
hosts: ["www.nasa.gov"]
reads: today: {
	title: "Space picture of the day"
	feed: ["https://www.nasa.gov/feeds/iotd-feed/"]
	max: 8
}
```
