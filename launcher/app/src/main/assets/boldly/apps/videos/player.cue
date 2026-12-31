// What the player shows around the picture. Each part reads a capability,
// with the playing item's fields filled in ({id}, {seriesId}, {parent}).
// Delete a part to turn it off; a part with nothing to show stays hidden
// (a film has no episodes). show: "list" is a button that opens a row to
// pick from; show: "end" is a button by the times, offered again when the
// video ends, and played on its own after countdown seconds (0 waits).
episodes: {read: "media.list", with: {series: "{seriesId}"}, show: "list", label: "Episodes"}
next: {read: "media.next", with: {id: "{id}"}, show: "end", label: "Next episode", countdown: 10}
// Keeps a copy on this phone as you watch, so it plays on with no
// connection; a video's copy goes once it's watched. mobile: also fill
// ahead over mobile data (else only on Wi-Fi). space: the most gigabytes
// kept, oldest first. Delete this line to stream only.
offline: {keep: true, mobile: false, space: 5}
