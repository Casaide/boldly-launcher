package casa.cassidy.boldly

private var failed = 0

private fun check(what: String, got: Any?, want: Any?) {
    if (got != want) { failed++; println("FAIL $what: got $got, want $want") } else println("ok   $what")
}

fun main() {
    val h = 2400f
    // The bug: closed, but left a little way up over the dock.
    check("closed but part way up goes back down", SheetRest.target(2300f, h, open = false, dragging = false, moving = false), h)
    check("open but part way down goes fully open", SheetRest.target(300f, h, open = true, dragging = false, moving = false), 0f)
    check("closed and at rest stays", SheetRest.target(h, h, open = false, dragging = false, moving = false), null)
    check("open and at rest stays", SheetRest.target(0f, h, open = true, dragging = false, moving = false), null)
    check("a finger on it: left alone", SheetRest.target(1200f, h, open = false, dragging = true, moving = false), null)
    check("on its way: left alone", SheetRest.target(1200f, h, open = true, dragging = false, moving = true), null)
    // The screen grew after it closed (a bar went away): it follows.
    check("closed at an old, shorter height moves to the new one", SheetRest.target(2200f, h, open = false, dragging = false, moving = false), h)
    check("before the screen is measured: left alone", SheetRest.target(0f, 0f, open = false, dragging = false, moving = false), null)
    // A drag that never got its finger lift.
    check("dropped mostly open: opens", SheetRest.dropped(500f, h), true)
    check("dropped a little way up: closes", SheetRest.dropped(2000f, h), false)
    if (failed > 0) { println("$failed failed"); kotlin.system.exitProcess(1) }
    println("all passed")
}
