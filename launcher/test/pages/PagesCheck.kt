package casa.cassidy.boldly

private var failed = 0

private fun check(what: String, got: Float, want: Float) {
    if (got != want) { failed++; println("FAIL $what: got $got, want $want") } else println("ok   $what")
}

private fun same(what: String, got: List<String>, want: List<String>) {
    if (got != want) { failed++; println("FAIL $what: got $got, want $want") } else println("ok   $what")
}

fun main() {
    // Moving things on a page. Items: search, three apps (one row), a widget, a card.
    val items = listOf("search", "a", "b", "c", "widget", "card")
    val spans = listOf(0..0, 1..3, 4..4, 5..5)
    same("the widget moved to the top", Reorder.move(items, spans, 2, 0), listOf("widget", "search", "a", "b", "c", "card"))
    same("the apps row moves as one", Reorder.move(items, spans, 1, 3), listOf("search", "widget", "card", "a", "b", "c"))
    same("no move leaves it as it was", Reorder.move(items, spans, 1, 1), items)
    // An item that shows nothing (index 2) travels with the block before it.
    same("a hidden item stays with its block", Reorder.move(listOf("s", "w", "broken", "c"), listOf(0..0, 1..1, 3..3), 1, 2), listOf("s", "c", "w", "broken"))
    same("an item before every block stays first", Reorder.move(listOf("broken", "s", "w"), listOf(1..1, 2..2), 1, 0), listOf("broken", "w", "s"))
    same("past the end is ignored", Reorder.move(items, spans, 0, 9), items)
    check("dragged past one block's middle", Reorder.slot(listOf(50f, 150f, 250f), 0, 160f).toFloat(), 1f)
    check("dragged up above the first", Reorder.slot(listOf(50f, 150f, 250f), 2, 20f).toFloat(), 0f)
    check("not yet past the next middle", Reorder.slot(listOf(50f, 150f, 250f), 0, 140f).toFloat(), 0f)

    // One page on the left (-1), none on the right.
    check("a short slow drag goes back home", Paging.target(-0.2f, 0f, -1f, 0f), 0f)
    check("past halfway, slow, stays on the page", Paging.target(-0.6f, 0f, -1f, 0f), -1f)
    check("a quick flick toward the page opens it", Paging.target(-0.1f, -2f, -1f, 0f), -1f)
    check("a quick flick back from the page goes home", Paging.target(-0.9f, 2f, -1f, 0f), 0f)
    check("no page on the right: a flick that way stays home", Paging.target(0f, 3f, -1f, 0f), 0f)
    check("never past the last page", Paging.target(-1f, -3f, -1f, 0f), -1f)
    // Two on the left: a flick moves one page, not two.
    check("a flick from the first page goes to the second", Paging.target(-1.2f, -2f, -2f, 1f), -2f)
    check("a gentle flick under the threshold settles nearest", Paging.target(-1.4f, -0.5f, -2f, 1f), -1f)
    // A wide picture (1300×1688) on a 1080×2340 screen.
    val wide = Paging.frames(1300, 1688, 1080f, 2340f, 0.5f, true, 1, 0)
    check("a wide picture fills the screen's height", wide.scale, 2340f / 1688f)
    check("home shows its middle", wide.base, (1080f - 1300 * wide.scale) / 2f)
    check("one page left slides into all the room on that side", wide.step, -wide.base)
    val right = Paging.frames(1300, 1688, 1080f, 2340f, 0.5f, true, 1, 2)
    check("two pages right share that side's room", right.step, -right.base / 2f)
    val edge = Paging.frames(1300, 1688, 1080f, 2340f, 0f, true, 1, 0)
    check("home at the left edge: no room for a left page", edge.step, 0f)
    check("focus never pulls the picture off the screen", edge.base, 0f)
    // A picture shaped like the screen grows a little to have room.
    val narrow = Paging.frames(1080, 2340, 1080f, 2340f, 0.5f, true, 1, 0)
    check("a screen-shaped picture grows 12%", narrow.scale, 1.12f)
    check("still, with spread off", Paging.frames(1300, 1688, 1080f, 2340f, 0.5f, false, 1, 0).step, 0f)
    check("still, with no pages", Paging.frames(1300, 1688, 1080f, 2340f, 0.5f, true, 0, 0).step, 0f)
    if (failed > 0) { println("$failed failed"); kotlin.system.exitProcess(1) }
    println("all passed")
}
