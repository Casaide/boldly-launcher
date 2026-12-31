package casa.cassidy.boldly

// Where the All apps sheet belongs when nothing is moving it: fully open
// (0) or fully closed (the screen's height), never part way, where it
// would cover the dock and take its taps. Kept apart from views so it can
// be checked on its own (test/sheet).
object SheetRest {
    // Where it should go now, or null to leave it: it's being dragged, it's
    // on its way somewhere, or it's already at rest.
    fun target(y: Float, height: Float, open: Boolean, dragging: Boolean, moving: Boolean): Float? {
        if (dragging || moving || height <= 0f) return null
        val rest = if (open) 0f else height
        return if (y == rest) null else rest
    }

    // A drag that ended without its finger lifting (cancelled, or home
    // left mid-drag): open only if it was mostly open.
    fun dropped(y: Float, height: Float) = y < height / 2f
}
