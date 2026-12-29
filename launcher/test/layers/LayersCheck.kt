package casa.cassidy.boldly

// Drags starting at a grid of points over each open layer: home must never
// get one that lands on the layer. Layers are described the way Boldly lays
// them out on a 1080 x 2400 screen.
class Box(val l: Float, val t: Float, val r: Float, val b: Float, override val takes: Boolean, val children: List<Box> = emptyList(), override val shown: Boolean = true) : Layers.Node {
    override fun has(x: Float, y: Float) = x >= l && x < r && y >= t && y < b
    override fun kids(x: Float, y: Float) = children.map { it to ((x - l) to (y - t)) }
}

var failed = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) failed++ }

fun grid(): List<Pair<Float, Float>> = (0 until 1080 step 60).flatMap { x -> (0 until 2400 step 80).map { y -> x + 30f to y + 40f } }

fun main() {
    val W = 1080f; val H = 2400f
    // Full-screen layers: a scrim that takes touches, with cards, gaps and a header on it.
    val modal = mapOf(
        "catch-up" to Box(0f, 0f, W, H, true, listOf(Box(0f, 0f, W, 1700f, true, listOf(Box(60f, 300f, 1020f, 420f, false), Box(60f, 460f, 1020f, 900f, true))))),
        "reply sheet" to Box(0f, 0f, W, H, true, listOf(Box(0f, 1400f, W, H, true))),
        "code view" to Box(0f, 0f, W, H, true),
        "capabilities" to Box(0f, 0f, W, H, true, listOf(Box(0f, 500f, W, H, true))),
        "widget picker" to Box(0f, 0f, W, H, true),
        "made app" to Box(0f, 0f, W, H, true),
        "first screen" to Box(0f, 0f, W, H, true),
    )
    for ((name, layer) in modal) check("$name owns every point of the screen", grid().all { (x, y) -> Layers.owns(layer, x, y) })
    // The result card stays over home: it owns its own card, home keeps the rest.
    val card = Box(36f, 1500f, W - 36f, 2050f, true, listOf(Box(20f, 20f, 200f, 80f, false)))
    val results = Box(0f, 0f, W, H, false, listOf(card))
    check("result card owns every point on the card, gaps included", grid().filter { (x, y) -> card.has(x, y) }.all { (x, y) -> Layers.owns(results, x, y) })
    check("result card leaves home the rest", grid().filterNot { (x, y) -> card.has(x, y) }.none { (x, y) -> Layers.owns(results, x, y) })
    // A notice pill owns only itself.
    val pill = Box(300f, 2100f, 780f, 2200f, true)
    check("notice owns only the pill", grid().all { (x, y) -> Layers.owns(pill, x, y) == pill.has(x, y) })
    // Something hidden or faded out owns nothing.
    check("a closed layer owns nothing", grid().none { (x, y) -> Layers.owns(Box(0f, 0f, W, H, true, shown = false), x, y) })
    // A card slid up by a swipe still owns where it is now (kids in their own coordinates).
    val nested = Box(0f, 0f, W, H, false, listOf(Box(100f, 100f, 500f, 500f, false, listOf(Box(50f, 50f, 150f, 150f, true)))))
    check("nested parts are found in their own coordinates", Layers.owns(nested, 200f, 200f) && !Layers.owns(nested, 120f, 120f))
    println(if (failed == 0) "all passed" else "$failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
