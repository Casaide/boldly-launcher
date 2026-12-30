package casa.cassidy.boldly

private var failed = 0

private fun check(what: String, got: Float, want: Float) {
    if (got != want) { failed++; println("FAIL $what: got $got, want $want") } else println("ok   $what")
}

fun main() {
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
    if (failed > 0) { println("$failed failed"); kotlin.system.exitProcess(1) }
    println("all passed")
}
