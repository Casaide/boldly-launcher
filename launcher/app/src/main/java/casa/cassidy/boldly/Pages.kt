package casa.cassidy.boldly

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.SearchManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.round

// The title the first builds wrote into pages/glance.cue.
private const val SEEDED_TITLE = "Glance"

// A page made with Add a page.
private const val NEW_PAGE = """// A page you added. "Add a widget" at the bottom of the page fills it;
// hold anything on it to move it. GUIDE.md ("Pages") explains every field.
items: []
"""

// Pages beside home, the way most launchers have a page to the left: swipe
// right from home to see it, swipe back, Back or Home to return. Each page
// is a file, pages/<name>.cue, and home.cue "pages" says which sit on each
// side. A page is a scrolling column: a web search bar, Boldly's widgets,
// other apps' widgets (a news app's, a weather app's), rows of apps, cards.
class Pages(
    private val act: HomeActivity,
    private val folder: Folder,
    private val widgets: Widgets,
    // A Boldly widget (widgets/<name>.cue) ready to show, or null.
    private val made: (String) -> View?,
) {
    val pager = FrameLayout(act)
    var home: View? = null
    // Called when the pager comes to rest: true while a page is showing.
    var onSettled: (Boolean) -> Unit = {}
    // Called as the pages move: where they are (0 home, -1 the first page to
    // the left) and how many there are each side, for the background.
    var onMove: (Float, Int, Int) -> Unit = { _, _, _ -> }
    val notes = ArrayList<String>()

    private val left = ArrayList<Page>()
    private val right = ArrayList<Page>()
    private val built = HashMap<String, Page>()
    private var at = 0f
    // How many pages there are to the left and to the right of home.
    val sides get() = left.size to right.size
    private var anim: ValueAnimator? = null
    private var top = 0
    private var bottom = 0
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)

    // A block is what a page shows for one item of its file, or for a run of
    // apps (one row): span is where its items sit in the file.
    private class Block(val view: View, val span: IntRange)
    private class Page(val name: String, val key: String, val root: FrameLayout, val scroll: ScrollView, val column: LinearLayout, val made: List<View>, val header: (() -> Unit)?, val blocks: List<Block>)

    val showing get() = at != 0f
    // Whether there's a page that way: -1 left, 1 right.
    fun can(way: Int) = if (way < 0) left.isNotEmpty() else right.isNotEmpty()
    val position get() = at

    // Reads home.cue's pages and their files, rebuilding only the pages
    // whose file (or the look) changed.
    fun show(setup: Setup, cell: CellPaint, icons: IconStore, store: AppStore) {
        notes.clear()
        val look = setup.look
        val wanted = HashSet<String>()
        fun side(names: List<String>, into: ArrayList<Page>) {
            into.clear()
            for (name in names) {
                val spec = folder.page(name)
                if (spec == null) { notes += "home.cue lists the page \"$name\", but pages/$name.cue isn't there."; continue }
                // Rebuilt when the page, a Boldly widget on it, or the look changes.
                val parts = (spec.optJSONArray("items") ?: JSONArray()).list().filterIsInstance<JSONObject>()
                    .filter { it.has("widget") }.joinToString("|") { widgets.spec(it.optString("widget")).toString() }
                val key = "${spec}|$parts|${look.paper}|${look.ink}|${look.accent}|${look.card}|${look.dark}"
                val old = built[name]
                val page = old?.takeIf { it.key == key } ?: runCatching { build(name, spec, key, look, cell, icons, store) }
                    .onFailure { notes += "pages/$name.cue couldn't be shown: ${it.message}" }.getOrNull() ?: continue
                // Built again (a move, a size): it stays where it was scrolled to.
                if (old != null && old !== page) old.scroll.scrollY.takeIf { it > 0 }?.let { y -> page.scroll.post { page.scroll.scrollTo(0, y) } }
                built[name] = page
                wanted += name
                into += page
            }
        }
        side(if (act.safe) emptyList() else setup.pages("left"), left)
        side(if (act.safe) emptyList() else setup.pages("right").filter { it !in setup.pages("left") }, right)
        built.keys.filter { it !in wanted }.forEach { built.remove(it) }
        val keep = (left + right).map { it.root }.toSet()
        for (i in pager.childCount - 1 downTo 0) if (pager.getChildAt(i) !in keep) pager.removeViewAt(i)
        (left + right).forEach { p -> if (p.root.parent == null) pager.addView(p.root, FrameLayout.LayoutParams(-1, -1)) }
        val clamped = at.coerceIn(-left.size.toFloat(), right.size.toFloat())
        if (clamped != at) { at = clamped; if (!showing) onSettled(false) }
        place()
    }

    fun insets(top: Int, bottom: Int) {
        this.top = top; this.bottom = bottom
        built.values.forEach { pad(it.column) }
    }

    private fun pad(c: LinearLayout) = c.setPadding(act.dp(16f).toInt(), top + act.dp(28f).toInt(), act.dp(16f).toInt(), bottom + act.dp(32f).toInt())

    // Live values changed: Boldly's widgets on pages redraw.
    fun refresh() = built.values.forEach { p -> p.made.forEach { (it as? MadeWidget)?.refresh(); (it as? ReadingWidget)?.refresh() }; p.header?.invoke() }

    // ---- Moving between pages ---------------------------------------------

    // A finger caught the pager while it was moving: it takes over.
    fun catch(): Boolean {
        val a = anim ?: return false
        if (!a.isRunning) return false
        a.cancel(); anim = null
        return true
    }

    fun grab() { anim?.cancel(); anim = null }

    fun drag(to: Float) {
        at = to.coerceIn(-left.size.toFloat(), right.size.toFloat())
        place()
    }

    // The finger let go: on to the next page or back, by how far and how fast.
    fun settle(velocity: Float) {
        val w = pager.width.takeIf { it > 0 } ?: return go(round(at))
        go(Paging.target(at, -velocity / w, -left.size.toFloat(), right.size.toFloat()))
    }

    fun go(to: Float) {
        anim?.cancel()
        if (to == at) { finished(); return }
        if (to == 0f) hideKeyboard()
        val from = at
        anim = ValueAnimator.ofFloat(from, to).apply {
            duration = (200 + 120 * abs(to - from)).toLong().coerceAtMost(380)
            interpolator = ease
            addUpdateListener { at = it.animatedValue as Float; place() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(a: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(a: android.animation.Animator) { if (!cancelled) { at = to; place(); finished() } }
            })
            start()
        }
    }

    fun home(now: Boolean = false) {
        if (!showing) return
        if (now) { anim?.cancel(); at = 0f; place(); hideKeyboard(); finished() } else go(0f)
    }

    private fun finished() { anim = null; onSettled(showing) }

    private fun place() {
        val w = (pager.width.takeIf { it > 0 } ?: act.resources.displayMetrics.widthPixels).toFloat()
        home?.translationX = -at * w
        left.forEachIndexed { k, p -> put(p.root, -(k + 1f), w) }
        right.forEachIndexed { k, p -> put(p.root, k + 1f, w) }
        onMove(at, left.size, right.size)
    }

    private fun put(v: View, pos: Float, w: Float) {
        val d = pos - at
        v.translationX = d * w
        val show = abs(d) < 1f
        if (show && v.visibility != View.VISIBLE) rise(v)
        v.visibility = if (show) View.VISIBLE else View.INVISIBLE
    }

    // As a page comes into view its parts rise into place one after another.
    private fun rise(root: View) {
        val column = built.values.firstOrNull { it.root === root }?.column ?: return
        val lift = act.dp(18f)
        for (i in 0 until column.childCount) column.getChildAt(i).apply {
            animate().cancel()
            translationY = lift; alpha = 0f
            animate().translationY(0f).alpha(1f).setStartDelay(30L * minOf(i, 8)).setDuration(340).setInterpolator(ease).start()
        }
    }

    private fun hideKeyboard() {
        val f = act.currentFocus as? EditText ?: return
        act.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(f.windowToken, 0)
        f.clearFocus()
    }

    // ---- Adding and removing pages ----------------------------------------

    // Add a page (hold menu on home): which side, then a new empty page
    // there, shown at once. Up to three each side.
    fun addPage() {
        // "Another" when there's one there already: a new page goes beside it, nothing is replaced.
        val ways = buildList {
            if (left.size < 3) add((if (left.isEmpty()) "On the left" else "Another on the left") to "left")
            if (right.size < 3) add((if (right.isEmpty()) "On the right" else "Another on the right") to "right")
        }
        if (ways.isEmpty()) { act.notice("Three pages each side is the most", null); return }
        act.ask.pick("Add a page", ways.map { it.first }, "Swipe to it from home") { k ->
            val side = ways[k].second
            val name = generateSequence(2) { it + 1 }.map { "page-$it" }.first { !folder.file("pages/$it").exists() }
            folder.addPage(name, side, NEW_PAGE, "Added a page")
            act.reload()
            val to = if (side == "left") -left.size.toFloat() else right.size.toFloat()
            act.main.post { go(to) }
            act.notice("New page. Fill it with + Add a widget", "Undo" to { home(now = true); act.undoLast() })
        }
    }

    private fun removePage(name: String) =
        act.ask.confirm("Remove this page?", "Everything on it goes too. Undo is on the note that follows, and in the hold menu.", "Remove") {
            home(now = true)
            folder.removePage(name, "Removed a page")
            act.reload()
            act.notice("Page removed", "Undo" to { act.undoLast() }, long = true)
        }

    // ---- Building a page ----------------------------------------------------

    private fun build(name: String, spec: JSONObject, key: String, look: Look, cell: CellPaint, icons: IconStore, store: AppStore): Page {
        val column = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        pad(column)
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            isFillViewport = true
            addView(column, FrameLayout.LayoutParams(-1, -2))
        }
        val root = FrameLayout(act).apply {
            // A soft veil over the background so the page reads, with the strands still behind.
            background = ColorDrawable(Wash.alpha(look.paper, if (look.dark) 0.80f else 0.74f))
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
        }
        val gap = act.dp(10f).toInt()
        // Widgets sit in frames inset by 4dp; everything else lines up with them.
        val inset = act.dp(4f).toInt()
        fun add(v: View, h: Int = -2) = column.addView(v, LinearLayout.LayoutParams(-1, h).apply {
            bottomMargin = gap
            // Boldly's widget frames reach the edge (their cards have their own
            // margin); everything else, other apps' widgets on a card included, insets.
            if (v !is WidgetFrame || v.background != null) { marginStart = inset; marginEnd = inset }
        })

        // The first builds seeded the left page with title "Glance"; that one
        // is Boldly's own, not the person's, so the date shows instead.
        val title = spec.optString("title").takeUnless { name == "glance" && it == SEEDED_TITLE }.orEmpty()
        val header = if (spec.optBoolean("header", true)) header(title, look) else null
        header?.let { (v, _) -> add(v) }
        val made = ArrayList<View>()
        val blocks = ArrayList<Block>()
        val run = ArrayList<String>()
        var runFrom = 0
        fun flush() { if (run.isNotEmpty()) { appsRow(run.toList(), cell, icons, store, name)?.let { add(it); blocks += Block(it, runFrom until runFrom + run.size) }; run.clear() } }
        val items = (spec.optJSONArray("items") ?: JSONArray()).list()
        if (items.size > 24) notes += "pages/$name.cue has ${items.size} items; the first 24 are shown."
        items.take(24).forEachIndexed { i, o ->
            if (o is String) { if (run.isEmpty()) runFrom = i; run += o; return@forEachIndexed }
            flush()
            val v = (o as? JSONObject)?.let { runCatching { item(name, i, it, look, cell, icons, store) }.onFailure { e -> notes += "pages/$name.cue item ${i + 1} couldn't be shown: ${e.message}" }.getOrNull() }
            if (o !is JSONObject) notes += "pages/$name.cue item ${i + 1} isn't an app or a {…} item."
            if (v != null) {
                add(v.view, v.height)
                blocks += Block(v.view, i..i)
                if (v.made != null) made += v.made
            }
        }
        flush()
        // Always a way to add something, so a page is never a dead end.
        add(TextView(act).apply {
            text = "+  Add a widget"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(look.accent)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            val p = act.dp(12f).toInt()
            setPadding(p, p, p, p)
            setOnClickListener { addWidget(name) }
        })
        add(TextView(act).apply {
            text = "Remove this page"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(look.soft)
            val p = act.dp(10f).toInt()
            setPadding(p, 0, p, p)
            setOnClickListener { removePage(name) }
        })
        return Page(name, key, root, scroll, column, made, header?.second, blocks)
    }

    private class Built(val view: View, val height: Int = -2, val made: View? = null)

    private fun item(page: String, i: Int, o: JSONObject, look: Look, cell: CellPaint, icons: IconStore, store: AppStore): Built? = when {
        o.has("search") -> Built(holder(page, i, o, search(o, look)))
        o.has("widget") -> {
            val name = o.optString("widget")
            val v = made(name)
            if (v == null) { notes += "pages/$page.cue: widgets/$name.cue is missing or can't be read."; null }
            else {
                // As tall as it needs, unless `rows` says otherwise: no empty space inside.
                val rows = if (o.has("rows")) rows(o, 1) else 0
                Built(frame(page, i, o, v, rows.coerceAtLeast(1), widgets.spec(name)?.optString("title"), wrap = rows == 0), if (rows == 0) -2 else rows * cell.height(true), v)
            }
        }
        o.has("android") -> android(page, i, o, look, cell, icons, store)
        o.has("apps") -> appsRow((o.optJSONArray("apps") ?: JSONArray()).list().filterIsInstance<String>(), cell, icons, store, page)?.let { Built(it) }
        o.has("text") -> Built(holder(page, i, o, Card(act, look, o.optString("title").ifBlank { null }, o.optString("text").take(280)) {}))
        else -> { notes += "pages/$page.cue item ${i + 1}: a kind Boldly doesn't know yet (${o.keys().asSequence().joinToString()})."; null }
    }

    private fun rows(o: JSONObject, default: Int) = (if (o.has("rows")) o.optInt("rows", default) else o.optJSONArray("size")?.optInt(1, default) ?: default).coerceIn(1, 6)

    // Apps in rows of four, opened with a tap; holding one gives its menu.
    private fun appsRow(refs: List<String>, cell: CellPaint, icons: IconStore, store: AppStore, page: String): View? {
        val apps = refs.mapNotNull { r -> store.resolve(r).also { if (it == null && store.apps.isNotEmpty()) notes += "$r isn't on the phone, so it isn't on its page." } }.distinctBy { it.key }.take(16)
        if (apps.isEmpty()) return null
        lateinit var grid: HomeGrid
        grid = HomeGrid(act, icons, cell, 4, true) { t ->
            (t as? Tile.AppTile)?.let { at -> AppTileView(act, icons, cell, at, true).also { v ->
                // Holding an app gives its menu; moved on, the whole row moves.
                v.press = HoldDrag(v,
                    tap = { act.launch(v.tile.app, screen(v, v.iconRect())) },
                    hold = { act.holdApp(v.tile.app, screen(v, v.iconRect()), Source.All, moves(page, grid, "row")) },
                    lift = { _, y -> lift(page, grid, y) }, move = { _, y -> moving?.to(y) }, drop = { _, _ -> moving?.drop() }, cancel = { moving?.cancel() }, pressed = v::pressed)
            } }
        }
        grid.show(apps.mapIndexed { i, a -> Tile.AppTile(a, i) })
        return grid
    }

    private fun screen(v: View, r: Rect): Rect {
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        return Rect(r).apply { offset(loc[0], loc[1]) }
    }

    // A widget on a page: hold it for its size and Remove.
    private fun frame(page: String, i: Int, o: JSONObject, content: View, rows: Int, title: String?, wrap: Boolean = false): WidgetFrame =
        WidgetFrame(act, Tile.WidgetTile(o, i, 4, rows, "page:$page:$i"), content).also { f ->
            if (wrap) (content.layoutParams as? FrameLayout.LayoutParams)?.height = FrameLayout.LayoutParams.WRAP_CONTENT
            f.onLift = { _, y -> lift(page, f, y) }
            f.onMove = { _, y -> moving?.to(y) }
            f.onDrop = { _, _ -> moving?.drop() }
            f.onCancel = { moving?.cancel() }
            f.onHold = { r ->
                val items = buildList {
                    addAll(moves(page, f, "widget"))
                    if (!wrap && rows < 6) add(MenuItem("Taller") { edit(page) { it[i] = o.put("rows", rows + 1).apply { remove("size") } } })
                    if (!wrap && rows > 1) add(MenuItem("Shorter") { edit(page) { it[i] = o.put("rows", rows - 1).apply { remove("size") } } })
                    add(MenuItem("Remove from this page") {
                        if (o.has("android")) o.optInt("id", -1).takeIf { it >= 0 }?.let { widgets.delete(it) }
                        edit(page) { it.removeAt(i) }
                    })
                }
                act.menu.show(act.stage, Rect(r.centerX(), r.top, r.centerX(), r.top), title, items)
            }
        }

    // Search, a card: held, they offer Move up and Move down; moved on, they lift.
    private fun holder(page: String, i: Int, o: JSONObject, content: View): WidgetFrame =
        WidgetFrame(act, Tile.WidgetTile(o, i, 4, 1, "page:$page:$i"), content).also { f ->
            (content.layoutParams as? FrameLayout.LayoutParams)?.height = FrameLayout.LayoutParams.WRAP_CONTENT
            f.onLift = { _, y -> lift(page, f, y) }
            f.onMove = { _, y -> moving?.to(y) }
            f.onDrop = { _, _ -> moving?.drop() }
            f.onCancel = { moving?.cancel() }
            f.onHold = { r ->
                val items = moves(page, f, when { o.has("search") -> "search"; o.has("android") -> "widget"; else -> "card" })
                if (items.isNotEmpty()) act.menu.show(act.stage, Rect(r.centerX(), r.top, r.centerX(), r.top), null, items)
            }
        }

    // ---- Moving things on a page ---------------------------------------------

    private fun pageNamed(name: String) = built.values.firstOrNull { it.name == name && it.root.parent != null }

    // Move up and Move down for a hold menu, where there's room that way.
    private fun moves(page: String, v: View, what: String): List<MenuItem> {
        val p = pageNamed(page) ?: return emptyList()
        val k = p.blocks.indexOfFirst { it.view === v }
        if (k < 0) return emptyList()
        return buildList {
            if (k > 0) add(MenuItem("Move $what up") { reorder(p, k, k - 1) })
            if (k < p.blocks.size - 1) add(MenuItem("Move $what down") { reorder(p, k, k + 1) })
        }
    }

    // Saves the page in the new order and offers Undo.
    private fun reorder(p: Page, from: Int, to: Int) {
        val before = (folder.page(p.name)?.optJSONArray("items") ?: JSONArray()).list()
        val after = Reorder.move(before, p.blocks.map { it.span }, from, to)
        if (after == before) return
        edit(p.name) { it.clear(); it.addAll(after) }
        act.notice("Moved", "Undo" to { edit(p.name) { it.clear(); it.addAll(before) } })
    }

    private var moving: Move? = null

    // A hold moved on: the block lifts and follows the finger.
    private fun lift(page: String, v: View, y: Float): Boolean {
        val p = pageNamed(page) ?: return false
        val k = p.blocks.indexOfFirst { it.view === v }
        if (k < 0 || p.blocks.size < 2) return false
        act.menu.dismiss()
        moving?.cancel()
        moving = Move(p, k, y)
        return true
    }

    // One block being dragged up or down its page: the others make room,
    // the page scrolls near its edges, and it drops into its place.
    private inner class Move(val p: Page, val from: Int, val y0: Float) {
        val v = p.blocks[from].view
        private val s0 = p.scroll.scrollY
        private val steps = p.blocks.map { b -> b.view.height + ((b.view.layoutParams as? LinearLayout.LayoutParams)?.let { it.topMargin + it.bottomMargin } ?: 0) }
        private val mids = p.blocks.map { it.view.top + it.view.height / 2f }
        private var slot = from
        private var lastY = y0
        private var speed = 0
        private val edge = object : Runnable {
            override fun run() {
                if (speed == 0 || moving !== this@Move) return
                p.scroll.scrollBy(0, speed)
                follow()
                p.scroll.postOnAnimation(this)
            }
        }

        init {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            v.translationZ = act.dp(8f)
            v.animate().scaleX(1.03f).scaleY(1.03f).alpha(0.94f).setDuration(120).start()
        }

        fun to(y: Float) {
            lastY = y
            follow()
            // Near the top or bottom of the page: it scrolls, faster nearer the edge.
            val loc = IntArray(2).also { p.scroll.getLocationOnScreen(it) }
            val zone = act.dp(88f)
            val topEdge = loc[1] + top + zone
            val bottomEdge = loc[1] + p.scroll.height - bottom - zone
            val was = speed
            speed = when {
                y < topEdge -> -(((topEdge - y) / zone).coerceIn(0f, 1f) * act.dp(14f)).toInt().coerceAtLeast(2)
                y > bottomEdge -> (((y - bottomEdge) / zone).coerceIn(0f, 1f) * act.dp(14f)).toInt().coerceAtLeast(2)
                else -> 0
            }
            if (was == 0 && speed != 0) p.scroll.postOnAnimation(edge)
        }

        private fun follow() {
            v.translationY = lastY - y0 + (p.scroll.scrollY - s0)
            val s = Reorder.slot(mids, from, mids[from] + v.translationY)
            if (s == slot) return
            slot = s
            p.blocks.forEachIndexed { j, b ->
                if (j == from) return@forEachIndexed
                val t = when {
                    j in (from + 1)..slot -> -steps[from].toFloat()
                    j in slot until from -> steps[from].toFloat()
                    else -> 0f
                }
                if (b.view.translationY != t) b.view.animate().translationY(t).setDuration(180).setInterpolator(ease).start()
            }
        }

        fun drop() {
            speed = 0
            moving = null
            val land = when {
                slot > from -> (from + 1..slot).sumOf { steps[it] }.toFloat()
                slot < from -> -(slot until from).sumOf { steps[it] }.toFloat()
                else -> 0f
            }
            v.animate().translationY(land).scaleX(1f).scaleY(1f).alpha(1f).setDuration(160).setInterpolator(ease).withEndAction {
                v.translationZ = 0f
                if (slot == from) return@withEndAction
                // Put the views in their new order at once, so nothing jumps
                // while the page is saved and built again.
                val at = p.column.indexOfChild(p.blocks[slot].view)
                val lp = v.layoutParams
                p.column.removeView(v)
                p.column.addView(v, at, lp)
                p.blocks.forEach { it.view.animate().cancel(); it.view.translationY = 0f }
                reorder(p, from, slot)
            }.start()
        }

        fun cancel() {
            speed = 0
            if (moving === this) moving = null
            p.blocks.forEach { it.view.animate().translationY(0f).setDuration(160).setInterpolator(ease).start() }
            v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(160).withEndAction { v.translationZ = 0f }.start()
        }
    }

    // Another app's widget. With an id it's set up and shows; without one
    // (written by hand or by an agent) the page offers to add it, because
    // Android asks the person the first time.
    // Another app's widget sits on the same rounded card as Boldly's own,
    // its corners rounded too, so it doesn't stand out square and dull.
    private fun card(f: View, content: View, look: Look) {
        f.background = GradientDrawable().apply {
            cornerRadius = act.dp(22f); setColor(look.glass)
            if (look.dark) setStroke(act.dp(1f).toInt(), Wash.alpha(look.ink, 0.10f))
        }
        f.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        f.clipToOutline = true
        content.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, act.dp(18f))
        }
        content.clipToOutline = true
    }

    private fun android(page: String, i: Int, o: JSONObject, look: Look, cell: CellPaint, icons: IconStore, store: AppStore): Built? {
        val id = o.optInt("id", -1)
        val info = if (id >= 0) widgets.manager.getAppWidgetInfo(id) else null
        val ref = o.optString("android")
        if (info != null) {
            val v = widgets.hostView(o) ?: return null
            val cw = (act.resources.displayMetrics.widthPixels - act.dp(32f)) / 4f
            val rows = rows(o, widgets.cells(info, cw, cell.height(true)).second)
            val set = o.has("rows") || o.has("size")
            // Without a set height: as tall as the widget's content, never under
            // the height its app asks for (a list of headlines needs that;
            // Android gives it in pixels already).
            val content = if (set) v else Fit(act, info.minHeight).apply { addView(v) }
            val f = frame(page, i, o, content, rows, info.loadLabel(act.packageManager))
            f.onSized = { w, h -> widgets.sized(v, w, h) }
            card(f, content, look)
            return Built(f, if (set) rows * cell.height(true) else -2)
        }
        // A kind of widget rather than an app: the weather or news app on this phone.
        if (ref.startsWith("@")) {
            val kind = ref.removePrefix("@")
            val p = ofKind(kind)
            // None on the phone yet: say so where it would be, with a way to pick one.
            if (p == null) return Built(holder(page, i, o, missing(look, kind) { addWidget(page, i) }))
            return Built(holder(page, i, o, offer(look, icons, store, kind.replaceFirstChar { it.uppercase() }, p, listOf(p)) { bind(page, i, o, it) }))
        }
        val pkg = ref.substringBefore('/')
        val providers = providers(ref)
        if (providers.isEmpty()) {
            // No widget to offer: the app itself, so its news or weather is one tap away.
            val row = appsRow(listOf(pkg), cell, icons, store, page)
            if (row == null) notes += "pages/$page.cue: $pkg isn't on the phone." else notes += "pages/$page.cue: $pkg has no widget, so the app is shown instead."
            return row?.let { Built(it) }
        }
        return Built(holder(page, i, o, offer(look, icons, store, null, best(providers, null), providers) { bind(page, i, o, it) }))
    }

    // One line offering an app's widget: its icon, what it is, and Add. With
    // several widgets to choose from, Add asks which.
    private fun offer(look: Look, icons: IconStore, store: AppStore, kind: String?, first: AppWidgetProviderInfo, all: List<AppWidgetProviderInfo>, add: (AppWidgetProviderInfo) -> Unit): View {
        val pm = act.packageManager
        val pkg = first.provider.packageName
        val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        return LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val p = act.dp(14f).toInt()
            setPadding(p, p, act.dp(10f).toInt(), p)
            background = GradientDrawable().apply {
                cornerRadius = act.dp(22f); setColor(look.glass)
                if (look.dark) setStroke(act.dp(1f).toInt(), Wash.alpha(look.ink, 0.10f))
            }
            elevation = act.dp(1f)
            val icon = store.find(pkg)?.let { icons[it] }
            if (icon != null) addView(ImageView(act).apply { setImageBitmap(icon) }, LinearLayout.LayoutParams(act.dp(40f).toInt(), act.dp(40f).toInt()).apply { marginEnd = act.dp(12f).toInt() })
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                if (kind != null) addView(TextView(act).apply {
                    text = kind; isAllCaps = true; textSize = 12f; letterSpacing = 0.12f; setTextColor(look.accent)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                })
                addView(TextView(act).apply {
                    text = "$label's widget"; textSize = 16f; setTextColor(look.ink); maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                })
                addView(TextView(act).apply { text = "Shows here once you add it"; textSize = 13f; setTextColor(look.soft); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(pill(look, "Add") {
                if (all.size == 1) add(all[0]) else act.ask.pick("$label's widgets", all.map { it.loadLabel(pm) }) { add(all[it]) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(8f).toInt() })
        }
    }

    // The app widget for a kind ("weather", "news"): the first whose app or
    // widget name says so, from the apps people use for it most.
    private fun ofKind(kind: String): AppWidgetProviderInfo? {
        val words = KINDS[kind] ?: Regex(Regex.escape(kind), RegexOption.IGNORE_CASE)
        val pm = act.packageManager
        val all = runCatching { widgets.manager.installedProviders }.getOrNull().orEmpty().filter { it.provider.packageName != act.packageName }
        val label = { p: AppWidgetProviderInfo -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p.provider.packageName, 0)).toString() }.getOrDefault("") }
        val known = KNOWN[kind].orEmpty()
        val fits = all.filter { p -> p.provider.packageName in known || words.containsMatchIn(label(p)) || words.containsMatchIn(p.loadLabel(pm)) }
        val app = fits.minByOrNull { p -> known.indexOf(p.provider.packageName).let { if (it < 0) known.size else it } }?.provider?.packageName ?: return null
        return best(fits.filter { it.provider.packageName == app }, words)
    }

    // Of an app's widgets, the one that fits a page best: named for the kind, then the widest.
    private fun best(list: List<AppWidgetProviderInfo>, words: Regex?): AppWidgetProviderInfo =
        list.maxByOrNull { p -> (if (words != null && words.containsMatchIn(p.loadLabel(act.packageManager))) 100_000 else 0) + p.minWidth } ?: list.first()

    // An app's widgets, by "package" or "package/class" (class may start with ".").
    private fun providers(ref: String): List<AppWidgetProviderInfo> {
        val pkg = ref.substringBefore('/')
        val cls = ref.substringAfter('/', "").let { if (it.startsWith(".")) pkg + it else it }
        return runCatching { widgets.manager.getInstalledProvidersForPackage(pkg, null) }.getOrNull().orEmpty()
            .filter { cls.isEmpty() || it.provider.className == cls }
    }

    private fun bind(page: String, i: Int, o: JSONObject, p: AppWidgetProviderInfo) = widgets.bind(p) { id ->
        if (id != null) edit(page) { it[i] = o.put("android", p.provider.flattenToShortString()).put("id", id) }
    }

    // In place of a weather or news widget when no app on the phone has one:
    // what would be here, and Choose a widget, which puts the pick in its place.
    private fun missing(look: Look, kind: String, choose: () -> Unit): View = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val p = act.dp(14f).toInt()
        setPadding(p, p, act.dp(10f).toInt(), p)
        background = GradientDrawable().apply {
            cornerRadius = act.dp(22f); setColor(look.glass)
            if (look.dark) setStroke(act.dp(1f).toInt(), Wash.alpha(look.ink, 0.10f))
        }
        elevation = act.dp(1f)
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(act).apply {
                text = kind; isAllCaps = true; textSize = 12f; letterSpacing = 0.12f; setTextColor(look.accent)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            addView(TextView(act).apply {
                text = "No $kind app with a widget yet"; textSize = 15f; setTextColor(look.ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            // The phone's app store, searching for one, when there is a store.
            val find = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://search?q=" + android.net.Uri.encode("$kind widget")))
            if (find.resolveActivity(act.packageManager) != null) addView(TextView(act).apply {
                text = "Find a $kind app  ›"; textSize = 14f; setTextColor(look.accent)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(0, act.dp(6f).toInt(), act.dp(12f).toInt(), act.dp(2f).toInt())
                setOnClickListener { runCatching { act.startActivity(find) } }
            }) else addView(TextView(act).apply { text = "Or pick any widget for here"; textSize = 13f; setTextColor(look.soft) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(pill(look, "Choose", choose), LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(8f).toInt() })
    }

    // Add a widget from the page itself: an app that has widgets, then which
    // one. With at, the pick takes that item's place.
    private fun addWidget(page: String, at: Int? = null) {
        // The same picker as home's, with every widget shown at its size;
        // on a page it fits its content, so no size is kept.
        val on = (folder.page(page)?.optJSONArray("items") ?: JSONArray()).list().filterIsInstance<JSONObject>()
            .mapNotNull { o -> o.optString("widget").takeIf { it.isNotEmpty() }?.let { "g:$it" } }.toSet()
        act.openWidgetPicker("Add a widget to this page", on) { item, info ->
            item.remove("size")
            val put = { list: MutableList<Any>, o: JSONObject -> if (at != null && at < list.size) list[at] = o else list += o }
            if (info == null) edit(page) { put(it, item) }
            else widgets.bind(info) { id -> if (id != null) edit(page) { put(it, item.put("id", id)) } }
        }
    }

    // Changes a page's items and saves the file, keeping its other keys and comments.
    private fun edit(page: String, change: (MutableList<Any>) -> Unit) {
        val spec = folder.page(page) ?: JSONObject()
        val list = (spec.optJSONArray("items") ?: JSONArray()).list().toMutableList()
        change(list)
        spec.put("items", JSONArray(list))
        folder.write("pages/$page", spec)
        act.reload()
    }

    // The top of a page: the day and date, and a line with the next alarm and
    // the battery. Calm, not a big heading. A `title` replaces the date.
    private fun header(title: String, look: Look): Pair<View, () -> Unit> {
        val big = TextView(act).apply {
            textSize = 24f; setTextColor(look.ink); includeFontPadding = false
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val line = TextView(act).apply { textSize = 14f; setTextColor(look.soft); setPadding(0, act.dp(6f).toInt(), 0, 0) }
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dp(4f).toInt(), act.dp(4f).toInt(), 0, act.dp(10f).toInt())
            addView(big); addView(line)
        }
        val fill = {
            val now = java.util.Date()
            big.text = title.ifBlank { java.text.SimpleDateFormat("EEEE, d MMMM", java.util.Locale.getDefault()).format(now) }
            line.text = facts(now).joinToString("  ·  ")
            line.visibility = if (line.text.isEmpty()) View.GONE else View.VISIBLE
        }
        fill()
        return box to fill
    }

    private fun facts(now: java.util.Date): List<String> = buildList {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        add(when (hour) { in 5..11 -> "Good morning"; in 12..17 -> "Good afternoon"; in 18..22 -> "Good evening"; else -> "Good night" })
        runCatching { act.getSystemService(android.app.AlarmManager::class.java).nextAlarmClock }.getOrNull()?.let { a ->
            if (a.triggerTime - now.time in 0..24 * 3600_000L) add("Alarm " + android.text.format.DateFormat.getTimeFormat(act).format(java.util.Date(a.triggerTime)))
        }
        act.getSystemService(android.os.BatteryManager::class.java)?.let { b ->
            val pc = b.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
            if (pc in 0..100) add(if (b.isCharging) "$pc%, charging" else "$pc%")
        }
    }

    // ---- Web search -----------------------------------------------------------

    // A search bar. Searches go to the phone's own search app (Google's when
    // it's there), or to `engine`; a web address opens as it is. Boldly
    // itself sends nothing anywhere.
    @SuppressLint("ClickableViewAccessibility")
    private fun search(o: JSONObject, look: Look): View {
        val engine = o.optString("engine")
        val field = EditText(act).apply {
            hint = o.optString("hint").ifBlank { "Search the web" }
            background = null
            textSize = 17f
            setTextColor(look.ink)
            setHintTextColor(look.soft)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(0, 0, 0, 0)
        }
        field.setOnEditorActionListener { _, id, ev ->
            if (id == EditorInfo.IME_ACTION_SEARCH || ev?.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN) {
                val q = field.text.toString()
                hideKeyboard()
                field.setText("")
                web(q, engine)
                true
            } else false
        }
        return LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { cornerRadius = act.dp(28f); setColor(look.glass) }
            elevation = act.dp(1f)
            setPadding(act.dp(20f).toInt(), 0, act.dp(6f).toInt(), 0)
            minimumHeight = act.dp(56f).toInt()
            isClickable = true
            setOnClickListener { field.requestFocus(); act.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0) }
            addView(field, LinearLayout.LayoutParams(0, -2, 1f))
            if (o.optBoolean("voice", true)) addView(ImageView(act).apply {
                setImageDrawable(act.getDrawable(R.drawable.g_mic)?.mutate()?.apply { setTint(look.accent) })
                contentDescription = "Search by voice"
                val p = act.dp(10f).toInt()
                setPadding(p, p, p, p)
                background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Wash.alpha(look.accent, 0.2f)), null, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(-1) })
                setOnClickListener { voice() }
            }, LinearLayout.LayoutParams(act.dp(44f).toInt(), act.dp(44f).toInt()))
        }
    }

    private fun web(text: String, engine: String) {
        val q = text.trim()
        if (q.isEmpty()) return
        val intent = searchIntent(q, engine)
        runCatching { act.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
            runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url(ENGINES.getValue("duckduckgo"), q))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { act.notice("No app on this phone can search the web", null) }
        }
    }

    private fun voice() {
        runCatching { act.startActivity(Intent(RecognizerIntent.ACTION_WEB_SEARCH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { act.notice("No app on this phone does voice search", null) }
    }

    private fun pill(look: Look, label: CharSequence, run: () -> Unit) = TextView(act).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val h = act.dp(16f).toInt()
        setPadding(h, act.dp(9f).toInt(), h, act.dp(9f).toInt())
        minHeight = act.dp(40f).toInt()
        setTextColor(look.accent)
        background = GradientDrawable().apply { cornerRadius = act.dp(20f); setColor(Wash.alpha(look.accent, 0.12f)) }
        setOnClickListener { run() }
    }

    companion object {
        // Search engines by name; `engine` may also be any https address with %s for the words.
        val ENGINES = mapOf(
            "duckduckgo" to "https://duckduckgo.com/?q=%s",
            "google" to "https://www.google.com/search?q=%s",
            "startpage" to "https://www.startpage.com/do/search?query=%s",
            "brave" to "https://search.brave.com/search?q=%s",
            "ecosia" to "https://www.ecosia.org/search?q=%s",
            "kagi" to "https://kagi.com/search?q=%s",
            "bing" to "https://www.bing.com/search?q=%s",
        )
        // What a widget kind means, in app and widget names, and the apps known for it.
        private val KINDS = mapOf(
            "weather" to Regex("weather|forecast|météo|meteo|wetter|tiempo|погода|времето|прогноза", RegexOption.IGNORE_CASE),
            "news" to Regex("news|headlines|nachrichten|noticias|новини|новости", RegexOption.IGNORE_CASE),
        )
        private val KNOWN = mapOf(
            "weather" to listOf("org.breezyweather", "com.google.android.apps.weather", "com.accuweather.android", "com.weather.Weather", "com.handmark.expressweather", "com.yahoo.mobile.client.android.weather", "com.samsung.android.weather"),
            "news" to listOf("com.checkitt", "com.google.android.apps.magazines", "flipboard.app", "bbc.mobile.news.ww", "bbc.mobile.news.uk", "com.guardian", "com.nytimes.android", "mnn.Android", "com.reuters.news"),
        )
        private val ADDRESS = Regex("^(https?://)?[\\w-]+(\\.[\\w-]+)+(:\\d+)?(/\\S*)?$", RegexOption.IGNORE_CASE)

        fun url(template: String, q: String) = template.replace("%s", Uri.encode(q))

        // What a search does: a web address opens as it is; a named or given
        // engine opens in the browser; otherwise the phone's search app.
        fun searchIntent(q: String, engine: String): Intent {
            if (!q.contains(' ') && ADDRESS.matches(q)) return Intent(Intent.ACTION_VIEW, Uri.parse(if (q.startsWith("http", true)) q else "https://$q"))
            val template = ENGINES[engine.lowercase()] ?: engine.takeIf { it.startsWith("https://") && it.contains("%s") }
            if (template != null) return Intent(Intent.ACTION_VIEW, Uri.parse(url(template, q)))
            return Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q)
        }

    }
}

// Holds another app's widget at the height its content needs (measured
// without a limit, so nothing inside can stretch it down the page), and
// at least min; the widget then fills exactly that.
@android.annotation.SuppressLint("ViewConstructor")
private class Fit(context: android.content.Context, private val min: Int) : FrameLayout(context) {
    override fun onMeasure(w: Int, h: Int) {
        val c = getChildAt(0) ?: return super.onMeasure(w, h)
        c.measure(w, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        var tall = maxOf(c.measuredHeight, min)
        if (View.MeasureSpec.getMode(h) == View.MeasureSpec.EXACTLY) tall = View.MeasureSpec.getSize(h)
        c.measure(w, View.MeasureSpec.makeMeasureSpec(tall, View.MeasureSpec.EXACTLY))
        setMeasuredDimension(View.MeasureSpec.getSize(w), tall)
    }
}
