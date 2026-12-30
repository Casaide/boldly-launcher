// What the player shows around the picture. Each part reads a capability,
// with the playing item's fields filled in ({id}, {seriesId}, {parent}).
// Delete a part to turn it off; a part with nothing to show stays hidden
// (a film has no episodes). show: "list" is a button that opens a row to
// pick from; show: "end" is a button by the times, offered again when the
// video ends, and played on its own after countdown seconds (0 waits).
episodes: {read: "media.list", with: {series: "{seriesId}"}, show: "list", label: "Episodes"}
next: {read: "media.next", with: {id: "{id}"}, show: "end", label: "Next episode", countdown: 10}
