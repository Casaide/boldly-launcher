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
}
