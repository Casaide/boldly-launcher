package casa.cassidy.boldly

// Where a video really is, for telling Jellyfin. Until the picture shows at
// the place it started from (the jump there can take a moment, and the
// player says 0 meanwhile), the place is the one it started from: Boldly
// never reports a place it hasn't reached, so opening a video and leaving
// before it plays keeps your place.
class Place {
    var start = 0L      // where it was asked to start, ms
    var showing = false // a frame has been drawn
    var landed = true   // the jump to start is done

    fun begin(from: Long) { start = from; showing = false; landed = from <= 0 }
    fun drawn() { showing = true }
    fun jumped() { landed = true }

    // The place to report, given what the player says now.
    fun at(player: Long): Long = if (showing && landed) player else start
}
