package casa.cassidy.boldly

import android.app.AlertDialog
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

// Arranging home by hand: tiles for home and the dock, dragging between All
// apps, home, the dock and folders, and folders themselves. Every change is
// written into home.json or dock.json, the same files Claude edits, keeping
// entries this phone can't show (apps it doesn't have, kinds it doesn't know).
class Arrange(
    private val act: HomeActivity,
    private val icons: IconStore,
    private val store: AppStore,
    private val files: Folder,
    private val stage: FrameLayout,
    look: Look,
) {
    val cell = CellPaint(act, icons.size, look)
    val home = HomeGrid(act, icons, cell, 4, true) { make(it, false) }
    val dock = HomeGrid(act, icons, cell, 4, true) { make(it, true) }
    lateinit var setup: Setup
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)
    var widgets: (Tile.WidgetTile) -> View? = { null }

    // The drag in progress.
    private var dragged: Tile? = null
    val busy get() = dragged != null
    private var source: Source? = null
    private var ref: Any? = null
    private var floating: ImageView? = null
    private var offX = 0f
    private var offY = 0f
    private var target: Target = Target.None
    private val removePill = TextView(act).apply {
        text = "Remove"
        textSize = 15f
        setTextColor(0xFFFFFFFF.toInt())
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        val p = act.dp(14f).toInt()
        setPadding(p * 2, p, p * 2, p)
        background = GradientDrawable().apply { cornerRadius = act.dp(30f); setColor(0xE61A2444.toInt()) }
        alpha = 0f
        visibility = View.GONE
    }
    private var panel: View? = null
    val sheetOpen get() = panel != null
    private var fading: View? = null

    private sealed class Target {
        object None : Target()
        object Remove : Target()
        class HomeAt(val at: Int) : Target()
        class Into(val tile: Tile) : Target()
        class DockAt(val at: Int) : Target()
    }

    init {
        stage.addView(removePill, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
    }

    var look = look
        set(v) { field = v; cell.look = v; home.invalidateViews(); dock.invalidateViews() }

    private fun ViewGroup.invalidateViews() { for (i in 0 until childCount) getChildAt(i).invalidate() }
    private val homeRaw get() = (setup.home.optJSONArray(homeKey) ?: JSONArray()).list()
    private val homeKey get() = if (setup.home.has("items") || !setup.home.has("apps")) "items" else "apps"
    private val dockRaw get() = (setup.dock.optJSONArray("apps") ?: JSONArray()).list()

    // One item Boldly can't draw is skipped (and noted in status.json), never a crash.
    fun homeTiles(): List<Tile> = if (act.safe) emptyList() else homeRaw.mapIndexedNotNull { i, item -> runCatching { tile(i, item) }.onFailure { skipped["home item ${i + 1}"] = "home.json item ${i + 1} couldn't be shown: ${it.message}" }.getOrNull() }.distinctBy { it.key }

    val skipped = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun tile(i: Int, item: Any?): Tile? =
        when (item) {
            is String -> store.resolve(item)?.let { Tile.AppTile(it, i, 1, 1) }
            is JSONObject -> when {
                item.has("routine") -> (act.engine.routine(item.optString("routine")) ?: run { skipped["routine ${item.optString("routine")}"] = act.engine.problems[item.optString("routine")] ?: "routines/${item.optString("routine")}.cue is missing, so it isn't on home"; null })?.let { r ->
                    Tile.RoutineTile(item.optString("routine"), item.optString("label").ifEmpty { r.optString("title", item.optString("routine")) }, act.engine.glyphOf(r), i, act.engine.lit(r))
                }
                item.has("files") -> item.optString("files").takeIf { it.isNotEmpty() }?.let { f -> Tile.RoutineTile("files:$f", item.optString("label").ifEmpty { f.substringAfterLast('/') }, "folder", i) }
                item.has("view") && store.of(item) != null && !item.has("label") -> Tile.AppTile(store.of(item)!!, i, 1, 1)
                item.has("view") -> item.optString("view").takeIf { it.isNotEmpty() }?.let { v ->
                    val meta = casa.cassidy.boldly.kit.AppView.list(act).firstOrNull { it.optString("name") == v }
                    Tile.RoutineTile("view:$v", item.optString("label").ifEmpty { meta?.optString("title") ?: v }, meta?.optString("glyph") ?: "routine", i)
                }
                item.has("folder") -> Tile.FolderTile(item.optString("folder", "Folder"), (item.optJSONArray("apps") ?: JSONArray()).list().filterIsInstance<String>().mapNotNull(store::resolve), i)
                item.has("widget") || item.has("android") -> {
                    val size = item.optJSONArray("size")
                    val w = size?.optInt(0, 4)?.coerceIn(1, 4) ?: 4
                    val h = size?.optInt(1, 1)?.coerceIn(1, 4) ?: 1
                    Tile.WidgetTile(item, i, w, h, if (item.has("widget")) "g:" + item.optString("widget") else "a:" + item.optInt("id"))
                }
                else -> null
            }
            else -> null
        }

    fun dockTiles(): List<Tile> = dockRaw.take(5).mapIndexedNotNull { i, r -> store.of(r)?.let { Tile.AppTile(it, i) } }.distinctBy { it.key }

    fun show(s: Setup) {
        setup = s
        dock.labels = s.dockLabels
        home.show(homeTiles())
        val d = dockTiles()
        dock.columns = maxOf(4, d.size)
        dock.show(d)
    }

    private fun make(t: Tile, inDock: Boolean): View? = runCatching { makeTile(t, inDock) }.onFailure { skipped[t.key] = "${t.key} couldn't be drawn: ${it.message}" }.getOrNull()

    private fun makeTile(t: Tile, inDock: Boolean): View? = when (t) {
        is Tile.AppTile -> AppTileView(act, icons, cell, t, if (inDock) setup.dockLabels else true).also { v ->
            v.press = HoldDrag(v,
                tap = { act.launch(v.tile.app, screen(v, v.iconRect())) },
                hold = { act.holdApp(v.tile.app, screen(v, v.iconRect()), if (inDock) Source.Dock(v.tile.index) else Source.Home(v.tile.index)) },
                lift = { x, y -> lift(v.tile, if (inDock) Source.Dock(v.tile.index) else Source.Home(v.tile.index), v, v.iconRect(), x, y) },
                move = ::move, drop = ::drop, cancel = ::cancel, pressed = v::pressed)
        }
        is Tile.FolderTile -> FolderTileView(act, icons, cell, t, true).also { v ->
            v.press = HoldDrag(v,
                tap = { openFolder(v.tile.index) },
                hold = { holdFolder(v.tile.index, screen(v, v.iconRect())) },
                lift = { x, y -> lift(v.tile, Source.Home(v.tile.index), v, v.iconRect(), x, y) },
                move = ::move, drop = ::drop, cancel = ::cancel, pressed = v::pressed)
        }
        is Tile.RoutineTile -> RoutineTileView(act, cell, t, true, Wash.colours(setup)).also { v ->
            v.press = HoldDrag(v,
                tap = { act.openTile(v.tile.name) },
                hold = { act.holdRoutine(v.tile, screen(v, v.iconRect())) },
                lift = { x, y -> lift(v.tile, Source.Home(v.tile.index), v, v.iconRect(), x, y) },
                move = ::move, drop = ::drop, cancel = ::cancel, pressed = v::pressed)
        }
        is Tile.WidgetTile -> widgets(t)
        is Tile.Gap -> View(act)
    }

    private fun screen(v: View, r: Rect): Rect {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return Rect(r).apply { offset(loc[0], loc[1]) }
    }

    // Starts a drag from All apps.
    fun liftFromAll(app: App, iconOnScreen: Rect, x: Float, y: Float) = startDrag(Tile.AppTile(app, -1), Source.All, store.raw(app), iconOnScreen, x, y)

    // Starts a drag from a folder panel.
    fun liftFromFolder(folderIndex: Int, i: Int, app: App, iconOnScreen: Rect, x: Float, y: Float): Boolean {
        val f = homeRaw.getOrNull(folderIndex) as? JSONObject ?: return false
        val r = (f.optJSONArray("apps") ?: JSONArray()).list().getOrNull(i) ?: return false
        return startDrag(Tile.AppTile(app, -1), Source.InFolder(folderIndex, i), r, iconOnScreen, x, y)
    }

    private fun lift(t: Tile, from: Source, v: View, icon: Rect, x: Float, y: Float): Boolean {
        val r = when (from) {
            is Source.Home -> homeRaw.getOrNull(from.index)
            is Source.Dock -> dockRaw.getOrNull(from.index)
            else -> null
        } ?: return false
        return startDrag(t, from, r, screen(v, icon), x, y)
    }

    // Widgets: lifting one from home, or a new one from the picker (which
    // only fades while dragging, as its preview holds the touch).
    var newInfo: android.appwidget.AppWidgetProviderInfo? = null
    var onWidgetRemoved: (JSONObject) -> Unit = {}
    var bindAndInsert: (android.appwidget.AppWidgetProviderInfo, JSONObject, Int) -> Unit = { _, _, _ -> }

    fun liftWidget(t: Tile.WidgetTile, v: WidgetFrame, x: Float, y: Float): Boolean {
        val r = homeRaw.getOrNull(t.index) ?: return false
        return startDrag(t, Source.Home(t.index), r, screen(v, Rect(0, 0, v.width, v.height)), x, y, v.picture())
    }

    fun liftNew(item: JSONObject, info: android.appwidget.AppWidgetProviderInfo?, from: View, picker: View, x: Float, y: Float): Boolean {
        val size = item.optJSONArray("size")
        val w = size?.optInt(0, 4) ?: 4
        val h = size?.optInt(1, 1) ?: 1
        val cw = home.cellWidth()
        fading = picker
        picker.animate().alpha(0f).setDuration(140).start()
        picker.isClickable = false
        newInfo = info
        val loc = IntArray(2).also { from.getLocationOnScreen(it) }
        val pic = android.graphics.Bitmap.createBitmap(from.width.coerceAtLeast(1), from.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888).also { from.draw(android.graphics.Canvas(it)) }
        val rect = Rect(loc[0], loc[1], loc[0] + (cw * w).toInt(), loc[1] + home.cellHeight * h)
        return startDrag(Tile.WidgetTile(item, -1, w, h, "new"), Source.All, item, rect, x, y, pic)
    }

    private fun startDrag(t: Tile, from: Source, r: Any, icon: Rect, x: Float, y: Float, picture: android.graphics.Bitmap? = null): Boolean {
        // A folder panel only fades while its app is dragged: removing it
        // would end the drag's touches.
        panel?.let { p -> fading = p; panel = null; p.animate().alpha(0f).setDuration(140).start(); p.isClickable = false }
        act.closeAll()
        when (from) {
            is Source.Home -> home.pinned = t.key
            is Source.Dock -> dock.pinned = t.key
            else -> {}
        }
        dragged = t; source = from; ref = r
        val bmp = picture ?: when (t) {
            is Tile.AppTile -> icons[t.app]
            else -> null
        }
        val stageLoc = IntArray(2).also { stage.getLocationOnScreen(it) }
        val f = ImageView(act).apply {
            if (bmp != null) setImageBitmap(bmp) else if (t is Tile.FolderTile || t is Tile.RoutineTile) setImageBitmap(tilePicture(t))
            elevation = act.dp(10f)
            translationX = (icon.left - stageLoc[0]).toFloat()
            translationY = (icon.top - stageLoc[1]).toFloat()
        }
        offX = x - icon.left; offY = y - icon.top
        stage.addView(f, FrameLayout.LayoutParams(icon.width(), icon.height()))
        val grow = if (t is Tile.WidgetTile) 1.04f else 1.12f
        f.animate().scaleX(grow).scaleY(grow).setDuration(120).start()
        f.scaleType = ImageView.ScaleType.FIT_XY
        floating = f
        buzz(true)
        if (from !is Source.All) {
            removePill.visibility = View.VISIBLE
            removePill.translationY = stage.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars())?.top?.toFloat()?.plus(act.dp(12f)) ?: act.dp(40f)
            removePill.animate().alpha(1f).setDuration(150).start()
        }
        move(x, y)
        return true
    }

    private fun buzz(lift: Boolean) {
        val c = if (android.os.Build.VERSION.SDK_INT >= 30) (if (lift) android.view.HapticFeedbackConstants.GESTURE_START else android.view.HapticFeedbackConstants.CONFIRM) else android.view.HapticFeedbackConstants.VIRTUAL_KEY
        stage.performHapticFeedback(c)
    }

    // The tile that just landed gets a small, lively settle.
    private var landing: String? = null

    private fun land(grid: HomeGrid) {
        val key = landing ?: return
        val v = grid.view(key) ?: return
        landing = null
        v.scaleX = 0.82f; v.scaleY = 0.82f
        v.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(android.view.animation.OvershootInterpolator(2.6f)).start()
    }

    private fun tilePicture(t: Tile): android.graphics.Bitmap {
        val v = home.view(t.key) ?: return android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
        val b = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(b))
        val r = (v as? FolderTileView)?.iconRect() ?: (v as RoutineTileView).iconRect()
        return android.graphics.Bitmap.createBitmap(b, r.left, r.top, r.width(), r.height())
    }

    private fun base(grid: HomeGrid): List<Tile> {
        val src = source
        val all = if (grid === home) homeTiles() else dockTiles()
        return when {
            grid === home && src is Source.Home -> all.filter { it.index != src.index }
            grid === dock && src is Source.Dock -> all.filter { it.index != src.index }
            else -> all
        }
    }

    private fun inside(v: View, x: Float, y: Float): Pair<Float, Float>? {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        val lx = x - loc[0]
        val ly = y - loc[1]
        return if (lx >= 0 && ly >= 0 && lx < v.width && ly < v.height) lx to ly else null
    }

    fun dragMove(x: Float, y: Float) = move(x, y)
    fun dragDrop(x: Float, y: Float) = drop(x, y)
    fun dragCancel() = cancel()

    private fun move(x: Float, y: Float) {
        val f = floating ?: return
        val stageLoc = IntArray(2).also { stage.getLocationOnScreen(it) }
        f.translationX = x - offX - stageLoc[0]
        f.translationY = y - offY - stageLoc[1]
        val t = dragged ?: return
        val pill = inside(removePill, x, y)
        val dockSpot = inside(dock, x, y - act.dp(8f))
        // Home's grid reaches up to wherever the finger is above the dock,
        // so a drop in the empty middle of the screen lands at the end.
        val homeLoc = IntArray(2).also { home.getLocationOnScreen(it) }
        val overHome = dockSpot == null && pill == null && y < homeLoc[1] + home.height + act.dp(4f) && y > stageLoc[1] + act.dp(120f)
        target = when {
            pill != null && source !is Source.All -> Target.Remove
            dockSpot != null && t is Tile.AppTile -> {
                val b = base(dock)
                if (b.size >= 5) Target.None else {
                    val cols = maxOf(4, b.size + 1)
                    val cw = dock.width / cols.toFloat()
                    Target.DockAt(((dockSpot.first) / cw + 0.5f).toInt().coerceIn(0, b.size))
                }
            }
            overHome -> {
                val lx = x - homeLoc[0]
                val ly = (y - homeLoc[1]).coerceAtLeast(-1f)
                val hit = if (ly >= 0) home.under(lx, ly) else null
                if (hit != null && hit.second && t is Tile.AppTile && hit.first !is Tile.WidgetTile && !(source is Source.Home && hit.first.index == (source as Source.Home).index)) Target.Into(hit.first)
                else Target.HomeAt(if (ly < 0) base(home).size else home.insertAt(base(home), lx, ly))
            }
            else -> Target.None
        }
        preview()
    }

    private fun preview() {
        val t = dragged ?: return
        val gap = Tile.Gap(t.w, t.h)
        val hb = base(home)
        val db = base(dock)
        val tg = target
        home.show(if (tg is Target.HomeAt) hb.toMutableList().apply { add(tg.at.coerceIn(0, size), gap) } else hb)
        dock.columns = maxOf(4, db.size + if (tg is Target.DockAt) 1 else 0)
        dock.show(if (tg is Target.DockAt) db.toMutableList().apply { add(tg.at.coerceIn(0, size), gap) } else db)
        for (v in listOf(home, dock)) for (i in 0 until v.childCount) {
            val c = v.getChildAt(i)
            val into = tg is Target.Into && (c is AppTileView && c.tile.key == tg.tile.key || c is FolderTileView && c.tile.key == tg.tile.key)
            if (c is AppTileView) c.into = into
            if (c is FolderTileView) c.into = into
        }
        removePill.setBackgroundColorKeep(if (tg is Target.Remove) 0xF2D9473A.toInt() else 0xE61A2444.toInt())
    }

    private fun TextView.setBackgroundColorKeep(c: Int) { (background as GradientDrawable).setColor(c) }

    private fun drop(x: Float, y: Float) {
        move(x, y)
        val tg = target
        val f = floating
        // The icon glides into its gap, then the files change.
        val gapView = when (tg) {
            is Target.HomeAt -> home.view("gap")
            is Target.DockAt -> dock.view("gap")
            is Target.Into -> home.view(tg.tile.key)
            else -> null
        }
        if (f != null && gapView != null) {
            val loc = IntArray(2).also { gapView.getLocationOnScreen(it) }
            val stageLoc = IntArray(2).also { stage.getLocationOnScreen(it) }
            val wide = dragged is Tile.WidgetTile
            val iconX = if (wide) (loc[0] - stageLoc[0]).toFloat() else loc[0] + (gapView.width - f.width) / 2f - stageLoc[0]
            val iconY = if (wide) (loc[1] - stageLoc[1]).toFloat() else (loc[1] + cell.padTop - stageLoc[1]).toFloat()
            f.animate().translationX(iconX).translationY(iconY).scaleX(if (tg is Target.Into) 0.4f else 1f).scaleY(if (tg is Target.Into) 0.4f else 1f).setDuration(160).setInterpolator(ease).withEndAction {
                commit(tg)
                stage.post { stage.removeView(f) }
            }.start()
        } else {
            f?.animate()?.alpha(0f)?.scaleX(0.6f)?.scaleY(0.6f)?.setDuration(140)?.withEndAction { stage.removeView(f) }?.start()
            commit(tg)
        }
        floating = null
        hidePill()
    }

    private fun cancel() {
        ended()
        floating?.let { f -> f.animate().alpha(0f).setDuration(120).withEndAction { stage.removeView(f) }.start() }
        floating = null
        target = Target.None
        dragged = null
        hidePill()
        show(setup)
    }

    private fun ended() {
        home.pinned = null
        dock.pinned = null
        fading?.let { f -> fading = null; stage.post { stage.removeView(f) } }
    }

    private fun hidePill() = removePill.animate().alpha(0f).setDuration(120).withEndAction { removePill.visibility = View.GONE }.start()

    // Writes the drop into the files.
    private fun commit(tg: Target) {
        val src = source ?: return
        val r = ref ?: return
        val h = homeRaw.toMutableList()
        val d = dockRaw.toMutableList()
        val hb = base(home)
        // Anchors are the entries themselves, so removing the source first
        // can't shift where the drop goes.
        val homeAnchor = (tg as? Target.HomeAt)?.let { hb.getOrNull(it.at)?.let { t -> h[t.index] } }
        val db = dockTiles().filter { src !is Source.Dock || it.index != src.index }
        val dockAnchor = (tg as? Target.DockAt)?.let { db.getOrNull(it.at)?.let { t -> d[t.index] } }
        val intoEntry = (tg as? Target.Into)?.let { h[it.tile.index] }
        val info = newInfo
        newInfo = null
        dragged = null; source = null; ref = null; target = Target.None
        ended()
        if (tg is Target.None) { show(setup); return }
        // A new Android widget is bound first (Android may ask), then placed.
        if (r is JSONObject && r.has("android") && !r.has("id") && info != null && tg is Target.HomeAt) {
            val pos = homeAnchor?.let { a -> h.indexOfFirst { it === a } }?.takeIf { it >= 0 } ?: h.size
            buzz(false)
            show(setup)
            bindAndInsert(info, r, pos)
            return
        }
        if (tg is Target.Remove && r is JSONObject && r.has("android")) onWidgetRemoved(r)

        when (src) {
            is Source.Home -> h.removeAt(src.index)
            is Source.Dock -> d.removeAt(src.index)
            is Source.InFolder -> {
                val fo = h[src.folder] as JSONObject
                val apps = (fo.optJSONArray("apps") ?: JSONArray()).list().toMutableList()
                apps.removeAt(src.i)
                when (apps.size) {
                    0 -> h.removeAt(src.folder)
                    1 -> h[src.folder] = apps[0]
                    else -> fo.put("apps", JSONArray(apps))
                }
            }
            Source.All -> {}
        }
        when (tg) {
            is Target.HomeAt -> h.add(homeAnchor?.let { a -> h.indexOfFirst { it === a } }?.takeIf { it >= 0 } ?: h.size, r)
            is Target.DockAt -> d.add(dockAnchor?.let { a -> d.indexOfFirst { it === a } }?.takeIf { it >= 0 } ?: d.size, r)
            is Target.Into -> {
                val at = h.indexOfFirst { it === intoEntry }
                if (at >= 0) {
                    val e = h[at]
                    if (e is JSONObject && e.has("folder")) e.put("apps", (e.optJSONArray("apps") ?: JSONArray()).put(r))
                    else h[at] = JSONObject().put("folder", "Folder").put("apps", JSONArray().put(e).put(r))
                }
            }
            else -> {}
        }
        buzz(false)
        val grid = if (tg is Target.DockAt) dock else home
        landing = when (tg) {
            is Target.Into -> null
            else -> store.of(r)?.let { "app:${it.key}" }
        }
        if (src is Source.Home || src is Source.InFolder || tg is Target.HomeAt || tg is Target.Into) {
            setup.home.put(homeKey, JSONArray(h))
            files.write("home.json", setup.home)
        }
        if (src is Source.Dock || tg is Target.DockAt) {
            setup.dock.put("apps", JSONArray(d))
            files.write("dock.json", setup.dock)
        }
        act.reload()
        land(grid)
        if (tg is Target.Into) home.tiles.firstOrNull { it.index == h.indexOfFirst { e -> e === intoEntry }.let { i -> if (i < 0) -2 else i } }?.let { t ->
            home.view(t.key)?.let { v -> v.scaleX = 1.18f; v.scaleY = 1.18f; v.animate().scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start() }
        }
    }

    // Adds or removes an app by the hold menu.
    fun toggle(app: App, onDock: Boolean) {
        val key = if (onDock) "apps" else homeKey
        val json = if (onDock) setup.dock else setup.home
        val list = (json.optJSONArray(key) ?: JSONArray()).list().toMutableList()
        val there = list.any { store.of(it)?.key == app.key }
        if (there) list.removeAll { store.of(it)?.key == app.key } else if (!onDock || list.size < 5) list += store.raw(app)
        json.put(key, JSONArray(list))
        files.write(if (onDock) "dock.json" else "home.json", json)
        act.reload()
    }

    // Puts an item on home at pos (the end when past it) and saves.
    fun insert(item: JSONObject, pos: Int) {
        val h = homeRaw.toMutableList()
        h.add(pos.coerceIn(0, h.size), item)
        setup.home.put(homeKey, JSONArray(h))
        files.write("home.json", setup.home)
        landing = null
        act.reload()
    }

    fun homeSize() = homeRaw.size

    // Changes a widget's size in home.json.
    fun resize(index: Int, w: Int, h: Int) {
        val item = homeRaw.getOrNull(index) as? JSONObject ?: return
        item.put("size", JSONArray().put(w.coerceIn(1, 4)).put(h.coerceIn(1, 4)))
        files.write("home.json", setup.home)
        act.reload()
    }

    fun has(app: App, onDock: Boolean) = (if (onDock) dockRaw else homeRaw).any { store.of(it)?.key == app.key }

    // Removes whatever a hold menu was opened on.
    fun remove(from: Source) {
        when (from) {
            is Source.Home -> {
                val h = homeRaw.toMutableList()
                (h.getOrNull(from.index) as? JSONObject)?.takeIf { it.has("android") }?.let(onWidgetRemoved)
                h.removeAt(from.index); setup.home.put(homeKey, JSONArray(h)); files.write("home.json", setup.home)
            }
            is Source.Dock -> { val d = dockRaw.toMutableList(); d.removeAt(from.index); setup.dock.put("apps", JSONArray(d)); files.write("dock.json", setup.dock) }
            is Source.InFolder -> {
                val h = homeRaw.toMutableList()
                val fo = h.getOrNull(from.folder) as? JSONObject ?: return
                val apps = (fo.optJSONArray("apps") ?: JSONArray()).list().toMutableList()
                if (from.i !in apps.indices) return
                apps.removeAt(from.i)
                when (apps.size) {
                    0 -> h.removeAt(from.folder)
                    1 -> h[from.folder] = apps[0]
                    else -> fo.put("apps", JSONArray(apps))
                }
                setup.home.put(homeKey, JSONArray(h))
                files.write("home.json", setup.home)
                closeFolder()
            }
            Source.All -> return
        }
        act.reload()
    }

    // Folders.
    fun openFolder(index: Int) {
        val fo = homeRaw.getOrNull(index) as? JSONObject ?: return
        closeFolder()
        val apps = (fo.optJSONArray("apps") ?: JSONArray()).list().map { (it as? String)?.let(store::resolve) }
        val shown = apps.filterNotNull()
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = Wash.panel(act, look, Wash.colours(setup), act.dp(28f))
            elevation = act.dp(12f)
            val p = act.dp(14f).toInt()
            setPadding(p, p, p, p / 2)
        }
        val title = TextView(act).apply {
            text = fo.optString("folder", "Folder")
            textSize = 18f
            setTextColor(look.ink)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(act.dp(8f).toInt(), act.dp(4f).toInt(), 0, act.dp(6f).toInt())
            setOnClickListener { rename(index) }
        }
        val grid = AppGridView(act, icons, 4, true, look).apply {
            this.apps = shown
            onTap = { a, r -> closeFolder(); act.launch(a, r) }
            onHold = { a, r -> act.holdApp(a, r, Source.InFolder(index, apps.indexOfFirst { it?.key == a.key })) }
            onLift = { a, r, x, y -> liftFromFolder(index, apps.indexOfFirst { it?.key == a.key }, a, r, x, y) }
            onMove = ::move; onDrop = ::drop; onCancel = ::cancel
        }
        box.addView(title)
        box.addView(grid)
        val scrim = SwipeScrim(act) { closeFolder() }.apply {
            setBackgroundColor(0x33101626)
            addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
                val m = act.dp(14f).toInt()
                setMargins(m, m, m, dock.height + act.dp(20f).toInt() + (stage.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.navigationBars())?.bottom ?: 0))
            })
            alpha = 0f
        }
        stage.addView(scrim, stage.indexOfChild(removePill), FrameLayout.LayoutParams(-1, -1))
        box.translationY = act.dp(24f)
        scrim.animate().alpha(1f).setDuration(160).start()
        box.animate().translationY(0f).setDuration(220).setInterpolator(ease).start()
        panel = scrim
        act.backCallback(true)
    }

    // A bottom sheet in the same look as folders (a widget's full view, the
    // widget picker). Back or a tap outside closes it.
    fun openSheet(scrim: FrameLayout) {
        closeFolder()
        stage.addView(scrim, stage.indexOfChild(removePill), FrameLayout.LayoutParams(-1, -1))
        scrim.alpha = 0f
        scrim.animate().alpha(1f).setDuration(160).start()
        scrim.getChildAt(0)?.let { it.translationY = act.dp(40f); it.animate().translationY(0f).setDuration(240).setInterpolator(ease).start() }
        panel = scrim
        act.backCallback(true)
    }

    fun closeFolder(): Boolean {
        val p = panel ?: return false
        panel = null
        p.animate().alpha(0f).setDuration(140).withEndAction { stage.removeView(p) }.start()
        return true
    }

    private fun rename(index: Int) {
        val fo = homeRaw.getOrNull(index) as? JSONObject ?: return
        act.ask.ask("Folder name", "", "Folder name", emptyList(), "Save", fo.optString("folder", "Folder")) { name ->
            fo.put("folder", name)
            files.write("home.json", setup.home)
            closeFolder()
            act.reload()
        }
    }

    private fun holdFolder(index: Int, r: Rect) {
        act.menu.show(stage, r, (homeRaw.getOrNull(index) as? JSONObject)?.optString("folder"), listOf(
            MenuItem("Open") { openFolder(index) },
            MenuItem("Rename") { rename(index) },
            MenuItem("Remove folder") { remove(Source.Home(index)) },
        ))
    }
}

private typealias ViewGroup = android.view.ViewGroup
