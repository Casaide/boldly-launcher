package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import casa.cassidy.boldly.kit.Picture
import casa.cassidy.boldly.kit.ResultView
import org.json.JSONArray
import org.json.JSONObject

// Draws a Claude-made view (widgets/<name>.json, apps/<name>/app.json) with
// Android views: a root id, a flat list of components, and data. Parts:
// Text, Row, Column, Spacer, Bar, App, Button, List, plus any in `parts`.
// A widget is rebuilt whenever its live values change (small, so cheap). A
// full-screen view sets `bind` instead: the tree is built once, and every
// value is a binding that `bind` keeps and runs again on each change.
class WidgetRender(
    private val context: Context,
    private val icons: IconStore,
    private val store: AppStore,
    val look: Look,
    private val act: (JSONObject) -> Unit,
) {
    // Extra parts by component name, made by the host (dials, charts, tiles...).
    val parts: MutableMap<String, (JSONObject, Made) -> View?> = HashMap()

    // Set for views updated in place: each binding is handed here, and run.
    var bind: ((() -> Unit) -> Unit)? = null

    // Shown for a {path} that has no value yet.
    var missing = ""

    // The strands' colours, for drawn parts (Rings, Picture).
    var strands: IntArray = intArrayOf(look.accent, look.accent)
    // Building for a widget one row high: apps draw smaller so their names fit.
    var tight = false

    // What a part is made with: its place in the tree and the data it reads.
    inner class Made(private val byId: Map<String, JSONObject>, private val data: () -> JSONObject, val item: Any?, val depth: Int) {
        fun value(v: Any?): Any? = this@WidgetRender.value(v, data(), item)
        fun truthy(v: Any?): Boolean = this@WidgetRender.truthy(v)
        fun child(id: String): View? = part(byId, id, data, item, depth + 1)
        // A list's template, made for one of its items.
        fun each(id: String, of: Any?): View? = part(byId, id, data, of, depth + 1)
        fun on(f: () -> Unit) { val b = bind; if (b != null) b(f) else f() }
        fun click(action: JSONObject?): (() -> Unit)? = action?.optJSONObject("event")?.let { e -> { act(resolved(e, data(), item)) } }
    }

    fun build(view: JSONObject, data: JSONObject): View {
        val local = JSONObject(data.toString())
        view.optJSONObject("data")?.let { d -> d.keys().forEach { if (!local.has(it)) local.put(it, d.get(it)) } }
        return build(view) { local }
    }

    fun build(view: JSONObject, data: () -> JSONObject): View {
        val byId = HashMap<String, JSONObject>()
        val list = view.optJSONArray("components") ?: JSONArray()
        for (i in 0 until list.length()) list.optJSONObject(i)?.let { byId[it.optString("id")] = it }
        return part(byId, view.optString("root"), data, null, 0) ?: View(context)
    }

    // A list item may be a function, read again each time (a row that follows its device).
    private fun get(root: JSONObject, item: Any?, path: String): Any? {
        val absolute = path.startsWith("/")
        var cur: Any? = if (absolute) root else (if (item is Function0<*>) item() else item)
        for (k in path.trim('/').split('/').filter { it.isNotEmpty() }) {
            cur = when (cur) {
                is JSONObject -> cur.opt(k)
                is JSONArray -> k.toIntOrNull()?.let { cur.opt(it) }
                else -> null
            }
        }
        return cur
    }

    private fun value(v: Any?, root: JSONObject, item: Any?): Any? = when (v) {
        is JSONObject -> if (v.has("path")) get(root, item, v.getString("path")) else v
        is String -> if (!v.contains('{')) v else Regex("\\{([^}]+)\\}").replace(v) { m -> get(root, item, m.groupValues[1])?.takeIf { it != JSONObject.NULL }?.let { if (it is Double && it % 1 == 0.0) it.toLong().toString() else it.toString() } ?: missing }
        else -> v
    }

    // An event's context with its {path} values filled in at the moment of the tap.
    private fun resolved(e: JSONObject, root: JSONObject, item: Any?): JSONObject {
        val c = e.optJSONObject("context") ?: return e
        val out = JSONObject()
        c.keys().forEach { k -> out.put(k, deep(c.get(k), root, item) ?: JSONObject.NULL) }
        return JSONObject(e.toString()).put("context", out)
    }

    // Filled in all the way down: {"name": "media.play", "with": {"id": {"path": "id"}}}.
    private fun deep(v: Any?, root: JSONObject, item: Any?): Any? = when {
        v is JSONObject && !v.has("path") -> JSONObject().also { o -> v.keys().forEach { k -> o.put(k, deep(v.get(k), root, item) ?: JSONObject.NULL) } }
        v is JSONArray -> JSONArray((0 until v.length()).map { deep(v.get(it), root, item) ?: JSONObject.NULL })
        else -> value(v, root, item)
    }

    private fun truthy(v: Any?) = when (v) {
        null, JSONObject.NULL -> false
        is Boolean -> v
        is Number -> v.toDouble() != 0.0
        is String -> v.isNotEmpty() && v != "false"
        is JSONArray -> v.length() > 0
        else -> true
    }

    private fun part(byId: Map<String, JSONObject>, id: String, data: () -> JSONObject, item: Any?, depth: Int): View? {
        val p = byId[id] ?: return null
        if (depth > 14) return null
        val m = Made(byId, data, item, depth)
        val shown = { (!p.has("show") || truthy(m.value(p.get("show")))) && (!p.has("hide") || !truthy(m.value(p.get("hide")))) }
        if (bind == null && !shown()) return null
        val name = p.optString("component")
        val v = parts[name]?.invoke(p, m) ?: when (name) {
            "Text" -> text("", p.optString("style", "body")).also { t -> if (p.has("lines") || bind != null) t.maxLines = p.optInt("lines", if (p.optString("style") == "huge") 2 else 12) }.also { t -> m.on { t.text = m.value(p.opt("text"))?.toString() ?: "" } }
            "Row", "Column", "List" -> box(p, m)
            "Spacer" -> View(context).apply { layoutParams = LinearLayout.LayoutParams(0, if (p.has("size")) context.dp(p.optInt("size").toFloat()).toInt() else 0, 1f) }
            "Bar" -> Bar(context, look).also { b -> m.on { b.level = (m.value(p.opt("value")) as? Number)?.toFloat() ?: 0f; b.invalidate() } }
            "App" -> app(m.value(p.opt("app"))?.toString(), m.value(p.opt("label")), p.optJSONObject("action"), m)
            "Button" -> button(p, m)
            "Rings" -> drawn(m) { ResultView(context, look, strands).apply { compact = true }.rings(list(m.value(p.opt("items"))), p) }
            "Picture" -> drawn(m) {
                ResultView(context, look, strands).apply {
                    compact = true; rows = p.optInt("rows", 6); prefer = p.optString("as")
                    hint = Picture.Hint(p.optString("items"), p.optString("field"), p.optString("kind"), p.optString("unit"), p.optString("noun"), p.optString("time"), p.optJSONObject("rings"))
                    show(p.optString("verb"), m.value(p.opt("value")))
                }
            }
            else -> null
        } ?: return null
        if (bind != null && (p.has("show") || p.has("hide"))) m.on { v.visibility = if (shown()) View.VISIBLE else View.GONE }
        return v
    }

    // A drawn part, drawn again when its data changes (in place for full-screen views).
    private fun drawn(m: Made, make: () -> View): View {
        val holder = android.widget.FrameLayout(context)
        m.on { holder.removeAllViews(); holder.addView(make()) }
        return holder
    }

    private fun list(v: Any?): List<JSONObject> = when (v) {
        is JSONArray -> (0 until v.length()).mapNotNull { v.opt(it) as? JSONObject }
        is JSONObject -> v.keys().asSequence().firstNotNullOfOrNull { k -> v.opt(k) as? JSONArray }?.let(::list) ?: emptyList()
        else -> emptyList()
    }

    private fun box(p: JSONObject, m: Made): View {
        val row = p.optString("component") == "Row"
        val l = LinearLayout(context).apply {
            orientation = if (row) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = when (p.optString("align")) {
                "center" -> Gravity.CENTER
                "end" -> if (row) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.BOTTOM
                else -> if (row) Gravity.CENTER_VERTICAL else Gravity.TOP
            }
        }
        val gap = context.dp(p.optInt("gap", if (row) 8 else 0).toFloat()).toInt()
        val kids = ArrayList<View>()
        when (val c = p.opt("children")) {
            is JSONArray -> for (i in 0 until c.length()) m.child(c.optString(i))?.let(kids::add)
            is JSONObject -> {
                val path = JSONObject().put("path", c.optString("path"))
                val max = c.optInt("max", 20)
                if (bind == null) {
                    val items = m.value(path) as? JSONArray
                    if (items != null) for (i in 0 until minOf(items.length(), max)) m.each(c.optString("componentId"), items.get(i))?.let(kids::add)
                } else {
                    // One row per item, made again when the count changes; each
                    // row reads its item afresh, so it follows the live list.
                    val holder = LinearLayout(context).apply { orientation = l.orientation }
                    var had = -1
                    m.on {
                        val n = minOf((m.value(path) as? JSONArray)?.length() ?: 0, max)
                        if (n != had) {
                            had = n; holder.removeAllViews()
                            for (i in 0 until n) {
                                val at: () -> Any? = { (m.value(path) as? JSONArray)?.opt(i) }
                                m.each(c.optString("componentId"), at)?.let { holder.addView(it, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = gap }) }
                            }
                        }
                    }
                    kids.add(holder)
                }
            }
        }
        p.optString("child").takeIf { it.isNotEmpty() }?.let { m.child(it)?.let(kids::add) }
        val between = p.optString("align") == "between" && row
        // Two things set apart (words and buttons): the first takes the room
        // that's left, so long words shorten instead of pushing the rest off.
        val split = between && kids.size == 2
        kids.forEachIndexed { i, v ->
            if (between && i > 0 && !split) l.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            if (split && i == 0) { l.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = gap }); return@forEachIndexed }
            val lp = (v.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(if (row) -2 else -1, -2)
            if (v is Bar) { lp.width = -1; lp.height = context.dp(8f).toInt(); lp.topMargin = context.dp(6f).toInt() }
            if (i > 0 && !between) { if (row) lp.marginStart = gap else lp.topMargin = maxOf(lp.topMargin, gap) }
            if (row && p.optBoolean("even")) { lp.width = 0; lp.weight = 1f }
            else if (row && v is TextView && v !is Pill && !between) { lp.width = 0; lp.weight = 1f }
            l.addView(v, lp)
        }
        return l
    }

    private fun text(t: String, style: String) = TextView(context).apply {
        text = t
        isAllCaps = style == "label"
        maxLines = if (style == "body") 4 else 2
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(if (style == "small") look.soft else if (style == "label") look.accent else look.ink)
        when (style) {
            "title" -> { textSize = 16f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
            "big" -> { textSize = 34f; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); includeFontPadding = false }
            "huge" -> { textSize = 48f; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); includeFontPadding = false; maxLines = 1 }
            "small" -> textSize = 13f
            "label" -> { textSize = 12f; letterSpacing = 0.12f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
            else -> textSize = 15f
        }
    }

    // "on": a value that, when true, fills the button (a switch that is on).
    private fun button(p: JSONObject, m: Made) = Pill(context).apply {
        textSize = 14f
        gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val h = context.dp(14f).toInt()
        setPadding(h, context.dp(8f).toInt(), h, context.dp(8f).toInt())
        minHeight = context.dp(40f).toInt()
        m.on {
            text = m.value(p.opt("label"))?.toString() ?: ""
            val on = p.has("on") && m.truthy(m.value(p.get("on")))
            // A switch that is on: filled, and a tick before its label.
            if (on) text = "✓  $text"
            setTextColor(if (on) look.paper else look.accent)
            background = GradientDrawable().apply { cornerRadius = context.dp(20f); setColor(if (on) look.accent else Wash.alpha(look.accent, 0.12f)) }
        }
        m.click(p.optJSONObject("action"))?.let { f -> setOnClickListener { f() } }
    }

    private fun app(ref: String?, label: Any?, action: JSONObject?, m: Made): View? {
        val a = ref?.let(store::resolve) ?: return null
        val l = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val s = context.dp(if (tight) 30f else 40f).toInt()
            // Room for a name like "Messages" under an icon smaller than it.
            minimumWidth = context.dp(64f).toInt()
            addView(ImageView(context).apply { setImageBitmap(icons[a]) }, LinearLayout.LayoutParams(s, s))
            if (label != false) addView(text(label as? String ?: a.label, "small").apply { maxLines = 1; gravity = Gravity.CENTER })
            val tap = m.click(action)
            setOnClickListener { if (tap != null) tap() else act(JSONObject().put("name", "open").put("context", JSONObject().put("app", a.pkg))) }
        }
        return l
    }
}

// A button's text view, told apart from plain text when laying out rows.
class Pill(context: Context) : TextView(context)

@SuppressLint("ViewConstructor")
class Bar(context: Context, look: Look) : View(context) {
    var level = 0f
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Wash.alpha(look.ink, 0.10f) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.accent }
    private val r = RectF()
    override fun onDraw(canvas: Canvas) {
        val rad = height / 2f
        r.set(0f, 0f, width.toFloat(), height.toFloat()); canvas.drawRoundRect(r, rad, rad, track)
        r.set(0f, 0f, width * level.coerceIn(0f, 1f), height.toFloat()); canvas.drawRoundRect(r, rad, rad, fill)
    }
}

// One Claude-made widget on home: a soft card holding the rendered view,
// rebuilt when its live values change. If a value needs a permission, a
// line at the bottom offers it, so the widget is never just empty.
@SuppressLint("ViewConstructor")
class MadeWidget(
    context: Context,
    val name: String,
    private val spec: JSONObject,
    private val render: WidgetRender,
    private val live: Live,
    private val ask: (String) -> Unit,
) : LinearLayout(context) {
    val names: List<String> = (spec.optJSONArray("live") ?: JSONArray()).list().map { it.toString() }
    private var last = ""
    // Pushes the permission line to the bottom of a widget with a set height.
    private var push: View? = null
    private val oneRow = spec.optJSONArray("size")?.optInt(1) == 1

    // As tall as it needs (on a page) it takes no room to push into: a
    // weighted gap would otherwise stretch it down the whole page.
    override fun onMeasure(w: Int, h: Int) {
        (push?.layoutParams as? LayoutParams)?.weight = if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) 1f else 0f
        super.onMeasure(w, h)
    }

    init {
        orientation = VERTICAL
        val p = context.dp(14f).toInt()
        val v = if (oneRow) context.dp(8f).toInt() else p
        setPadding(p, v, p, v)
        background = GradientDrawable().apply {
            cornerRadius = context.dp(22f); setColor(render.look.glass)
            if (render.look.dark) setStroke(context.dp(1f).toInt(), Wash.alpha(render.look.ink, 0.10f))
        }
        elevation = context.dp(1f)
        refresh()
    }

    fun refresh() {
        val data = live.read(names)
        val key = data.toString()
        if (key == last) return
        last = key
        removeAllViews()
        push = null
        render.tight = oneRow
        addView(render.build(spec.getJSONObject("view"), data), LayoutParams(-1, -2))
        render.tight = false
        val needs = data.optJSONArray("needs")
        if (needs != null && needs.length() > 0) {
            val n = needs.getString(0)
            addView(View(context).also { push = it }, LayoutParams(0, 0, 1f))
            addView(TextView(context).apply {
                text = when (n) { "music" -> "Show what's playing"; "catchup" -> "Show who wrote"; else -> "Show my calendar" }
                textSize = 13f
                setTextColor(render.look.accent)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(0, context.dp(8f).toInt(), 0, 0)
                setOnClickListener { ask(n) }
            })
        }
    }
}

fun ViewGroup.children() = (0 until childCount).map { getChildAt(it) }
