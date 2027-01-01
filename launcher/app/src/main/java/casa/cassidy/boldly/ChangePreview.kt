package casa.cassidy.boldly

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// What a shared answer would add, drawn the way it will look on home:
// its widgets rendered for real, and its routines and folders as their
// tiles. Under each one of yours, what it can do. shows: the files the
// picture covers, so the sheet doesn't also say them in words.
class ChangePreview(private val c: Context, private val setup: Setup, private val store: AppStore) {
    private val look = setup.look
    private val strands = Wash.colours(setup)
    private val engine = Engine.of(c)
    private val cell by lazy { CellPaint(c, px(58f), look) }
    val shows = HashSet<String>()
    // Lines the picture says already, by how they start.
    val says = HashSet<String>()

    private fun px(v: Float) = c.dp(v).toInt()

    // files: path -> text, as they would be written. before: home as it is.
    fun build(files: Map<String, String>, before: JSONObject): View? {
        val after = files["home.cue"]?.let { t -> runCatching { Cue.parse(t) }.getOrNull() ?: Swap.lenient(t) }
        val had = items(before).map { it.toString() }.toSet()
        val added = after?.let { items(it).filter { i -> i.toString() !in had } }.orEmpty()

        val widgets = LinkedHashSet<String>()
        val tiles = ArrayList<View>()
        val notes = ArrayList<View>()
        val routines = LinkedHashSet<String>()
        added.forEach { i ->
            when {
                i is JSONObject && i.has("widget") -> widgets += i.optString("widget")
                i is JSONObject && i.has("routine") -> routines += i.optString("routine")
                i is JSONObject && i.has("files") -> tiles += tile("files:${i.optString("files")}", i.optString("label").ifEmpty { i.optString("files").substringAfterLast('/') }, "folder")
            }
        }
        files.keys.filter { it.startsWith("widgets/") }.forEach { widgets += it.removePrefix("widgets/").removeSuffix(".cue").removeSuffix(".json") }
        files.keys.filter { it.startsWith("routines/") }.forEach { routines += it.removePrefix("routines/").removeSuffix(".cue") }

        val drawn = widgets.mapNotNull { n -> widget(n, files) }.toMutableList()
        // Whole apps and plugins: a card each, saying what they bring.
        files.keys.filter { it.startsWith("apps/") && (it.endsWith("/app.cue") || it.endsWith("/app.json")) }.forEach { k -> app(k, files[k]!!)?.let { drawn += it; shows += k } }
        files.keys.filter { it.startsWith("plugins/") && it.endsWith("/plugin.cue") }.forEach { k -> plugin(k, files[k]!!)?.let { drawn += it; shows += k } }
        files["menu.cue"]?.let { t -> menu(t)?.let { drawn += it } }
        routines.forEach { n ->
            val key = "routines/$n.cue"
            val r = (files[key] ?: File(Folder(c).dir, key).takeIf { it.exists() }?.readText())?.let { t -> runCatching { RoutineText.read(engine.syntax, t, n) }.getOrNull() } ?: return@forEach
            val title = r.optString("title").ifEmpty { n }
            tiles += tile(n, title, engine.glyphOf(r))
            notes += note(title, can(r))
            if (key in files) shows += key
        }
        if (drawn.isEmpty() && tiles.isEmpty()) return null
        // Home itself is said in pictures only when all that changes is what's on it.
        if (after != null && same(before, after)) shows += "home.cue"

        val panel = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            val p = px(12f); setPadding(p, px(10f), p, px(6f))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, strands.map { Wash.blend(if (look.dark) look.card else look.paper, it, if (look.dark) 0.22f else 0.30f) }.toIntArray()).apply { cornerRadius = c.dp(20f) }
        }
        panel.addView(label(if (added.isNotEmpty()) "NEW ON YOUR HOME SCREEN" else "NEW IN BOLDLY"))
        drawn.forEach { panel.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8f) }) }
        if (tiles.isNotEmpty()) panel.addView(HorizontalScrollView(c).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(c).apply { tiles.forEach { addView(it, LinearLayout.LayoutParams(px(84f), cell.height(true))) } })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(2f) })

        return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(panel)
            notes.forEach { addView(it) }
        }
    }

    private fun items(home: JSONObject): List<Any> = (home.optJSONArray("items") ?: JSONArray()).list()

    private fun same(a: JSONObject, b: JSONObject): Boolean {
        fun rest(o: JSONObject) = JSONObject(o.toString()).apply { remove("items") }.let { r -> r.keys().asSequence().sorted().map { it to r.get(it).toString() }.toList() }
        return rest(a) == rest(b)
    }

    // The widget as home will draw it, with today's values.
    private fun widget(n: String, files: Map<String, String>): View? {
        val key = files.keys.firstOrNull { it == "widgets/$n.cue" || it == "widgets/$n.json" }
        val text = key?.let { files[it] } ?: Folder(c).dir.let { d -> listOf("cue", "json").map { File(d, "widgets/$n.$it") }.firstOrNull { it.exists() }?.readText() } ?: return null
        val spec = runCatching { Cue.parse(text) }.getOrNull() ?: Swap.lenient(text) ?: return null
        if (!spec.has("view")) return null
        val icons = IconStore(c, px(58f)).apply { begin(look.dark) }
        val render = WidgetRender(c, icons, store, look) { }.also { it.strands = strands }
        val live = Live(c, store)
        fun made() = runCatching { MadeWidget(c, n, spec, render, live) { } }.getOrNull()
        val first = made() ?: return null
        if (key != null) shows += key
        // Its apps' logos load after it is first drawn: then it is drawn again.
        val holder = android.widget.FrameLayout(c).apply { addView(first) }
        icons.listen { made()?.let { holder.removeAllViews(); holder.addView(it) } }
        icons.warm(apps(spec).mapNotNull(store::resolve))
        return holder
    }

    private fun read(t: String): JSONObject? = runCatching { Cue.loose(t) }.getOrNull() ?: Swap.lenient(t)

    // A card: a round glyph, a name, a line under it, then its parts and a note.
    private fun card(glyph: String, colour: Int, title: String, sub: String, parts: List<Pair<String, Boolean>>, note: String) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        val p = px(14f); setPadding(p, p, p, px(12f))
        background = GradientDrawable().apply { cornerRadius = c.dp(20f); setColor(look.glass); if (look.dark) setStroke(px(1f), Wash.alpha(look.ink, 0.10f)) }
        addView(LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
            addView(android.widget.ImageView(c).apply {
                setImageDrawable(c.getDrawable(Glyphs.of(glyph))?.mutate()?.apply { setTint(android.graphics.Color.WHITE) })
                val q = px(9f); setPadding(q, q, q, q)
                background = GradientDrawable(GradientDrawable.Orientation.BL_TR, strands).apply { shape = GradientDrawable.OVAL }
            }, LinearLayout.LayoutParams(px(42f), px(42f)))
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; setPadding(px(12f), 0, 0, 0)
                addView(TextView(c).apply { text = title; textSize = 17f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
                if (sub.isNotEmpty()) addView(TextView(c).apply { text = sub; textSize = 13f; setTextColor(look.soft) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        // What it adds, one chip each: reads in the accent, acts in warm orange.
        if (parts.isNotEmpty()) addView(Flow(c, px(6f)).apply {
            parts.forEach { (t, acts) ->
                val col = if (acts) 0xFFE0603A.toInt() else colour
                addView(TextView(c).apply {
                    text = (if (acts) "⚡ " else "◉ ") + t; textSize = 13f; setTextColor(col)
                    setPadding(px(10f), px(5f), px(10f), px(5f))
                    background = GradientDrawable().apply { cornerRadius = c.dp(14f); setColor(Wash.alpha(col, 0.12f)) }
                })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10f) })
        if (note.isNotEmpty()) addView(TextView(c).apply { text = note; textSize = 12.5f; setTextColor(look.soft); setPadding(0, px(8f), 0, 0) })
    }

    // The hold menu as it will open, its new rows marked.
    private fun menu(t: String): View? {
        val after = read(t) ?: return null
        val before = runCatching { Cue.parse(Folder(c).file("menu").readText()) }.getOrDefault(JSONObject())
        val had = items(before).map { it.toString() }.toSet()
        val now = items(after)
        if (now.none { it.toString() !in had }) return null
        if (same(before, after)) shows += "menu.cue"
        says += "Hold menu apps:"
        val gone = items(before).filter { b -> now.none { it.toString() == b.toString() } }
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            val p = px(8f); setPadding(p, p, p, p)
            background = GradientDrawable().apply { cornerRadius = c.dp(20f); setColor(look.glass); if (look.dark) setStroke(px(1f), Wash.alpha(look.ink, 0.10f)) }
        }
        box.addView(label("WHEN YOU HOLD HOME").apply { setPadding(px(8f), px(2f), 0, px(4f)) })
        now.forEach { i ->
            val (glyph, name) = row(i)
            val new = i.toString() !in had
            box.addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(px(8f), px(5f), px(8f), px(5f))
                if (new) background = GradientDrawable().apply { cornerRadius = c.dp(12f); setColor(Wash.alpha(look.accent, 0.12f)) }
                addView(android.widget.ImageView(c).apply { setImageDrawable(c.getDrawable(Glyphs.of(glyph))?.mutate()?.apply { setTint(if (new) look.accent else look.soft) }) }, LinearLayout.LayoutParams(px(20f), px(20f)))
                addView(TextView(c).apply { text = name; textSize = 15f; setTextColor(look.ink); setPadding(px(12f), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
                if (new) addView(TextView(c).apply { text = "New"; textSize = 12f; setTextColor(look.accent); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
            })
        }
        // Rows it takes out, crossed through at the end.
        gone.forEach { i ->
            val (glyph, name) = row(i)
            box.addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(px(8f), px(5f), px(8f), px(5f)); alpha = 0.6f
                addView(android.widget.ImageView(c).apply { setImageDrawable(c.getDrawable(Glyphs.of(glyph))?.mutate()?.apply { setTint(look.soft) }) }, LinearLayout.LayoutParams(px(20f), px(20f)))
                addView(TextView(c).apply { text = name; textSize = 15f; setTextColor(look.soft); paintFlags = paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG; setPadding(px(12f), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(c).apply { text = "Goes"; textSize = 12f; setTextColor(look.soft) })
            })
        }
        return box
    }

    private val ROWS = mapOf(
        "open-file" to ("file" to "Open a file"), "recent-files" to ("file" to "Recent files"), "look" to ("look" to "Background and look"),
        "add-widget" to ("widget" to "Add widget"), "add-page" to ("screen" to "Add a page"), "add-folder" to ("folder" to "Add a folder"),
        "undo" to ("undo" to "Undo last change"), "share-setup" to ("share" to "Share my setup"), "apply-setup" to ("file" to "Apply a setup file"),
        "edit-menu" to ("edit" to "Edit this menu"), "your-files" to ("code" to "Your files"), "capabilities" to ("spark" to "What Boldly can do"),
        "abilities" to ("spark" to "What Boldly can do"), "playground" to ("playground" to "Playground"), "link" to ("link" to "Link with your computer"),
        "make" to ("spark" to "Make something"), "use-copied" to ("edit" to "Use what you copied"))

    private fun row(i: Any?): Pair<String, String> = when {
        i is String -> "app" to (store.resolve(i)?.label ?: i)
        i !is JSONObject -> "routine" to i.toString()
        i.has("menu") -> i.optString("icon").ifEmpty { "list" } to i.optString("menu")
        i.has("app") -> "app" to (i.optString("label").ifEmpty { null } ?: store.resolve(i.optString("app"))?.label ?: i.optString("app").removePrefix("@").replaceFirstChar { it.uppercase() })
        i.has("do") -> (ROWS[i.optString("do")] ?: ("routine" to i.optString("do"))).let { (g, l) -> g to i.optString("label").ifEmpty { l } }
        i.has("run") -> (engine.verb(i.optString("run"))?.glyph ?: "routine") to i.optString("label").ifEmpty { engine.title(i.optString("run")) }
        else -> (i.optString("icon").ifEmpty { "list" }) to i.optString("label").ifEmpty { "An item" }
    }

    private fun plugin(key: String, t: String): View? {
        val m = read(t) ?: return null
        val name = key.split('/')[1]
        val p = Plugins.Plugin(name, m, "", "")
        fun parts(k: String) = m.optJSONObject(k)?.let { o -> o.keys().asSequence().map { v -> o.optJSONObject(v)?.optString("title")?.ifEmpty { null } ?: v }.toList() }.orEmpty()
        val reaches = p.reaches
        val glyph = if (p.site.isNotEmpty()) "net" else if (p.feeds().isNotEmpty()) "list" else "net"
        return card(glyph, look.accent, p.title, reaches.firstOrNull()?.removePrefix("www.")?.let { "From $it" } ?: "A plugin",
            parts("reads").map { it to false } + parts("acts").map { it to true },
            "Off until you turn it on. " + if (reaches.isEmpty()) "It reaches no sites." else "It reaches ${reaches.joinToString(", ")} and nothing else.")
    }

    private fun app(key: String, t: String): View? {
        val m = read(t) ?: return null
        val title = m.optString("title").ifEmpty { key.split('/')[1] }
        val about = t.lineSequence().takeWhile { it.trimStart().startsWith("//") }.firstOrNull()?.trimStart('/', ' ')?.substringAfter(": ")?.takeIf { it.isNotEmpty() }.orEmpty()
        return card(m.optString("glyph").ifEmpty { "app" }, look.accent, title, "An app, in All apps", emptyList(), about)
    }

    // Every app a widget shows.
    private fun apps(o: Any?): List<String> = when (o) {
        is JSONObject -> listOfNotNull(o.optString("app").takeIf { o.optString("component") == "App" && it.isNotEmpty() }) + o.keys().asSequence().flatMap { apps(o.opt(it)) }.toList()
        is JSONArray -> o.list().flatMap(::apps)
        else -> emptyList()
    }

    private fun tile(name: String, title: String, glyph: String) =
        RoutineTileView(c, cell, Tile.RoutineTile(name, title, glyph, 0), true, strands)

    // What one of yours does when tapped, in words, acts first.
    private fun can(r: JSONObject): String {
        val used = engine.uses(r)
        val acts = used.filter { !it.reads }
        val risky = acts.filter { it.risky }
        return when {
            acts.isEmpty() -> "It only shows you an answer. It changes nothing on your phone."
            else -> "When you tap it, it can " + acts.joinToString(", ") { it.title.replaceFirstChar { ch -> ch.lowercase() } } + "." +
                (if (risky.isNotEmpty()) " Boldly asks you every time before it " + risky.joinToString(" or ") { it.title.replaceFirstChar { ch -> ch.lowercase() } } + "." else " Boldly asks you the first time.")
        }
    }

    private fun note(title: String, says: String) = TextView(c).apply {
        text = android.text.SpannableStringBuilder().apply {
            append(title, android.text.style.StyleSpan(Typeface.BOLD), 0)
            append("  ")
            append(says)
        }
        textSize = 14f; setTextColor(look.soft); setLineSpacing(0f, 1.12f)
        setPadding(px(4f), px(10f), px(4f), 0)
    }

    private fun label(t: String) = TextView(c).apply {
        text = t; textSize = 11f; setTextColor(look.ink); alpha = 0.7f; letterSpacing = 0.14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}

// Children in rows, wrapping to the next row when one is full.
class Flow(context: Context, private val gap: Int) : android.view.ViewGroup(context) {
    override fun onMeasure(w: Int, h: Int) {
        val max = MeasureSpec.getSize(w)
        var x = 0; var y = 0; var row = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            v.measure(MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
            if (x > 0 && x + v.measuredWidth > max) { x = 0; y += row + gap; row = 0 }
            x += v.measuredWidth + gap; row = maxOf(row, v.measuredHeight)
        }
        setMeasuredDimension(max, y + row)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val max = r - l
        var x = 0; var y = 0; var row = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (x > 0 && x + v.measuredWidth > max) { x = 0; y += row + gap; row = 0 }
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
            x += v.measuredWidth + gap; row = maxOf(row, v.measuredHeight)
        }
    }
}
