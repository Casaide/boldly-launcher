package casa.cassidy.boldly

private var failed = 0
private fun same(what: String, got: Long, want: Long) {
    if (got == want) println("ok   $what") else { println("FAIL $what: got $got, want $want"); failed++ }
}

fun main() {
    val p = Place()
    // Half watched at 20 minutes; the player says 0 until the jump lands.
    p.begin(1_200_000)
    same("before anything shows", p.at(0), 1_200_000)
    p.drawn()
    same("drawn, jump not landed", p.at(0), 1_200_000)
    p.jumped()
    same("landed: the player's place", p.at(1_203_000), 1_203_000)
    same("going back by hand is real", p.at(600_000), 600_000)

    // Left on the loading screen: the place it started from.
    val q = Place(); q.begin(900_000)
    same("left while loading", q.at(0), 900_000)

    // From the start: nothing to jump to.
    val r = Place(); r.begin(0)
    same("from the start, before it shows", r.at(0), 0)
    r.drawn()
    same("from the start, playing", r.at(5_000), 5_000)

    // The next video starts afresh.
    p.begin(300_000)
    same("next video, not yet shown", p.at(1_203_000), 300_000)

    if (failed > 0) { println("$failed failed"); kotlin.system.exitProcess(1) }
    println("all passed")
}
