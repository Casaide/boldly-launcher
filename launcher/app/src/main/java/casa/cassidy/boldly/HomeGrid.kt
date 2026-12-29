package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator

// Home's grid (and the dock): tiles flow into rows of `columns`, each taking
// its size in cells, filling the first space that fits. Every change, a
// file edit or a drag hovering, moves tiles from where they were to where
// they go, so nothing jumps.
@SuppressLint("ViewConstructor")
class HomeGrid(context: Context, private val icons: IconStore, val cell: CellPaint, var columns: Int, var labels: Boolean, private val make: (Tile) -> View?) : ViewGroup(context) {
    var tiles: List<Tile> = emptyList()
        private set
    private val views = LinkedHashMap<String, View>()
    private val spots = HashMap<String, Rect>()
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)
    var minColumns = columns

    // Icons drawn or decoded after a tile was put up arrive later: redraw
    // the tiles then (home, the dock and folder faces).
    init {
        icons.listen { for (i in 0 until childCount) getChildAt(i).invalidate() }
    }

    val cellHeight get() = cell.height(labels)
    fun cellWidth() = (width - paddingLeft - paddingRight) / columns.toFloat()

    // The tile being dragged: its view stays attached (hidden) while it's
    // out of the grid, because the drag's touches still go to it.
    var pinned: String? = null
        set(v) {
            val old = field
            field = v
            if (old != null && v == null && tiles.none { it.key == old }) { removeView(views.remove(old)); spots.remove(old) }
            if (old != null && v == null) views[old]?.visibility = VISIBLE
        }

    fun show(list: List<Tile>) {
        tiles = list
        val keep = list.map { it.key }.toSet()
        views.keys.filter { it !in keep && it != pinned }.forEach { k -> removeView(views.remove(k)); spots.remove(k) }
        pinned?.let { k -> views[k]?.visibility = if (k in keep) VISIBLE else INVISIBLE }
        list.forEach { t ->
            val v = views[t.key]
            when {
                v is AppTileView && t is Tile.AppTile -> v.bind(t, labels)
                v is FolderTileView && t is Tile.FolderTile -> v.bind(t, labels)
                v is RoutineTileView && t is Tile.RoutineTile -> v.bind(t, labels)
                v == null -> make(t)?.let { views[t.key] = it; addView(it) }
            }
        }
        requestLayout()
    }

    fun view(key: String) = views[key]

    // Drops matching views so the next show() makes them afresh (a new look).
    fun forget(which: (View) -> Boolean) {
        views.entries.filter { which(it.value) && it.key != pinned }.forEach { (k, v) -> removeView(v); views.remove(k); spots.remove(k) }
    }

    // Places each tile: (column, row) for the first spot it fits, in order.
    fun place(list: List<Tile>, cols: Int = columns): List<Pair<Int, Int>> {
        val taken = ArrayList<BooleanArray>()
        fun free(c: Int, r: Int, w: Int, h: Int): Boolean {
            if (c + w > cols) return false
            for (y in r until r + h) for (x in c until c + w) if (y < taken.size && taken[y][x]) return false
            return true
        }
        return list.map { t ->
            val w = t.w.coerceAtMost(cols)
            var r = 0
            var spot: Pair<Int, Int>? = null
            while (spot == null) {
                for (c in 0..cols - w) if (free(c, r, w, t.h)) { spot = c to r; break }
                if (spot == null) r++
            }
            while (taken.size < spot.second + t.h) taken += BooleanArray(cols)
            for (y in spot.second until spot.second + t.h) for (x in spot.first until spot.first + w) taken[y][x] = true
            spot
        }
    }

    private fun rows(list: List<Tile>) = place(list).zip(list).maxOfOrNull { (p, t) -> p.second + t.h } ?: 0

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val cw = (w - paddingLeft - paddingRight) / columns
        tiles.forEach { t ->
            views[t.key]?.measure(MeasureSpec.makeMeasureSpec(cw * t.w.coerceAtMost(columns), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(cellHeight * t.h, MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(w, paddingTop + paddingBottom + rows(tiles) * cellHeight)
    }

    private var lastTop = Int.MIN_VALUE

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cw = cellWidth()
        // The grid grows upwards from the dock; a tile that stays in its
        // row has still moved on screen, so it glides there too.
        val shift = if (lastTop == Int.MIN_VALUE) 0 else lastTop - t
        lastTop = t
        place(tiles).zip(tiles).forEach { (p, tile) ->
            val v = views[tile.key] ?: return@forEach
            val x = (paddingLeft + p.first * cw).toInt()
            val y = paddingTop + p.second * cellHeight
            val old = spots[tile.key]
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
            if (old != null && (old.left != x || old.top + shift != y) && isLaidOut) {
                v.translationX = (old.left - x) + v.translationX
                v.translationY = (old.top + shift - y) + v.translationY
                v.animate().translationX(0f).translationY(0f).setDuration(220).setInterpolator(ease).start()
            }
            spots[tile.key] = Rect(x, y, x + v.measuredWidth, y + v.measuredHeight)
        }
    }

    // The tile under a point in this view's coordinates, and whether the
    // point is near its centre (a drop there goes into it).
    fun under(x: Float, y: Float): Pair<Tile, Boolean>? {
        for (t in tiles) {
            if (t is Tile.Gap) continue
            val s = spots[t.key] ?: continue
            if (x >= s.left && x < s.right && y >= s.top && y < s.bottom) {
                val near = t.w == 1 && t.h == 1 && kotlin.math.abs(x - s.exactCenterX()) < s.width() * 0.3f && y < s.top + cell.padTop + cell.iconSize + cell.gap
                return t to near
            }
        }
        return null
    }

    // Where in the list a drop at this point goes: before the first tile
    // whose spot comes after the point in reading order.
    fun insertAt(list: List<Tile>, x: Float, y: Float): Int {
        val cw = cellWidth()
        val col = ((x - paddingLeft) / cw).toInt().coerceIn(0, columns - 1)
        val row = ((y - paddingTop) / cellHeight).toInt().coerceAtLeast(0)
        val places = place(list)
        for (i in list.indices) {
            val (c, r) = places[i]
            if (r > row || (r == row && c >= col)) return i
        }
        return list.size
    }

    fun spot(key: String): Rect? = spots[key]
}
