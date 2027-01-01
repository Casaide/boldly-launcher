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

        val drawn = widgets.mapNotNull { n -> widget(n, files) }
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
        panel.addView(label(if (added.isNotEmpty()) "NEW ON YOUR HOME SCREEN" else "NEW"))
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
