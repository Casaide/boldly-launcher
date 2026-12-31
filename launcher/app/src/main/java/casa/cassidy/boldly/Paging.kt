package casa.cassidy.boldly

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

// Where the pager comes to rest after a sideways drag, kept apart from the
// views so it can be checked off the phone. Positions count pages from
// home (0): the left pages are -1, -2…, the right ones 1, 2….
object Paging {
    // speed is in pages a second, toward the right-hand pages.
    fun target(at: Float, speed: Float, min: Float, max: Float): Float {
        val t = when {
            speed > 0.6f -> ceil(at)
            speed < -0.6f -> floor(at)
            else -> round(at)
        }
        return t.coerceIn(min, max)
    }

    class Frames(val scale: Float, val base: Float, val top: Float, val step: Float)

    // How a bw×bh picture fills a w×h screen with home around focus (0 left
    // edge, 1 right edge), and how far it slides per page: the room to each
    // side shared among that side's pages, at most half a screen. A picture
    // shaped like the screen grows a little so it has room; spread false
    // keeps it still.
    fun frames(bw: Int, bh: Int, w: Float, h: Float, focus: Float, spread: Boolean, left: Int, right: Int): Frames {
        var k = maxOf(w / bw, h / bh)
        if (spread && left + right > 0 && bw * k < w * 1.12f) k = w * 1.12f / bw
        val full = bw * k
        val spare = full - w
        val base = (w / 2f - full * focus).coerceIn(-spare, 0f)
        val room = listOfNotNull((-base / left).takeIf { left > 0 }, ((spare + base) / right).takeIf { right > 0 })
        val step = if (!spread || room.isEmpty()) 0f else minOf(w * 0.5f, room.min())
        return Frames(k, base, (h - bh * k) / 2f, step)
    }
}

// Putting things on a page in another order. A page shows blocks: one item
// of its file each, or a run of apps written one after another (one row).
// Items that show nothing (can't be read, past the first 24) travel with
// the block before them, so nothing in the file is lost or left behind.
object Reorder {
    // The items in the order they'd have with block `from` moved to place
    // `to` (both counted in blocks). spans: each block's items in the file.
    fun <T> move(items: List<T>, spans: List<IntRange>, from: Int, to: Int): List<T> {
        if (from == to || from !in spans.indices || to !in spans.indices) return items
        val starts = spans.map { it.first }
        // Before the first block: stays first.
        val head = items.indices.filter { it < starts.min() }
        val groups = spans.indices.map { b ->
            val end = spans.indices.map { spans[it].first }.filter { it > spans[b].last }.minOrNull() ?: items.size
            (spans[b].first until end).toList()
        }.toMutableList()
        val g = groups.removeAt(from)
        groups.add(to, g)
        return (head + groups.flatten()).map { items[it] }
    }

    // Where a block being dragged would land: the blocks it has passed.
    // mids: the middle of every block where it sits now; at: the middle of
    // the dragged one, where the finger has it.
    fun slot(mids: List<Float>, from: Int, at: Float): Int =
        mids.indices.count { it != from && mids[it] < at }
}
