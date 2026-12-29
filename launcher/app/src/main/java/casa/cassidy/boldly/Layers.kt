package casa.cassidy.boldly

// Who a touch belongs to when something is open over home. Anything laid
// over home (catch-up, sheets, the code view, results, made apps, the
// widget picker, notices) owns every touch that lands on a part of it that
// takes touches, for the whole gesture: home doesn't swipe, pull or hold
// under it. A full-screen layer that takes touches (a scrim) owns the
// whole screen, including the gaps between its cards.
object Layers {
    // What the rule needs to know about a view, so it can be tested off the phone.
    interface Node {
        val shown: Boolean
        val takes: Boolean
        fun has(x: Float, y: Float): Boolean
        // Children, with the point moved into each child's own coordinates.
        fun kids(x: Float, y: Float): List<Pair<Node, Pair<Float, Float>>>
    }

    fun owns(n: Node, x: Float, y: Float): Boolean {
        if (!n.shown || !n.has(x, y)) return false
        if (n.takes) return true
        return n.kids(x, y).any { (k, p) -> owns(k, p.first, p.second) }
    }
}
