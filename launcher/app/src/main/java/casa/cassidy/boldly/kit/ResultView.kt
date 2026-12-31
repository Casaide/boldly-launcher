package casa.cassidy.boldly.kit

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import casa.cassidy.boldly.Bar
import casa.cassidy.boldly.Engine
import casa.cassidy.boldly.Folder
import casa.cassidy.boldly.Look
import casa.cassidy.boldly.Wash
import casa.cassidy.boldly.dp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.sqrt

// Any capability's answer, drawn from its shape: Picture picks the
// kind from the answer's shape (plot, bars, meters, board, table, trace,
// readout, place, fields, raw) and the other kinds that fit are tabs. Shows
// a moving line the moment it starts, the seconds and Cancel when it takes a
// while, and for live streams (<group>.watch) it keeps taking and redraws
// in place until Stop or until it leaves the screen. The same view sits in
// the result card, Put together's Try, widgets and full-screen apps.
@SuppressLint("ViewConstructor")
class ResultView(context: Context, private val look: Look, private val strands: IntArray) : LinearLayout(context) {
    constructor(context: Context) : this(context, Folder(context).read(night(context)).look, Folder(context).read(night(context)).let { Wash.colours(it) })

    // Told once an answer is drawn: the plain sentence, the answer, and its place if it has one.
    var onShown: ((says: String, value: Any?, place: JSONObject?) -> Unit)? = null
    // Told when it fails or is cancelled.
    var onFailed: ((String) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private var worker: Thread? = null
    @Volatile private var live: String? = null
    private var picture: Picture? = null
    private var verbName = ""

    // The view showing now (plot, table, nearby…), and told when the person picks another.
    var kind = ""; private set
    var onPicked: ((String) -> Unit)? = null
    // The view picked before the answer came (a widget's), used if it fits.
    var prefer = ""

    // For a widget on home: no tabs, nothing to tap inside, at most `rows` rows.
    var compact = false
    // Fills the height it's given (a widget on home), pictures taking what's left.
    var fill = false
    // What a file's part says about its data, over what the shape says.
    var hint: Picture.Hint? = null
    var rows = 24

    init { orientation = VERTICAL }

    // ---- Running ------------------------------------------------------------------

    // Runs a capability through Boldly's engine (so it asks as usual) and draws the answer.
    fun run(name: String, params: JSONObject = JSONObject(), cause: String = "try") {
        stop()
        verbName = name
        if (name.endsWith(".watch")) { watch(name.removeSuffix(".watch"), params, cause); return }
        loading(scan = name.endsWith(".scan") || name.endsWith(".listen") || name.endsWith(".echo") || name == "location.get")
        lateinit var t0: Thread
        val t = Thread {
            val r = Engine.of(context).run(name, params, cause)
            if (Thread.currentThread().isInterrupted) return@Thread
            main.post { if (worker === t0) { worker = null; if (r.ok) show(name, r.value) else failed(r.error ?: "Not done") } }
        }
        t0 = t; worker = t; t.start()
    }

    fun stop() {
        worker?.interrupt(); worker = null
        live?.let { g -> live = null; Thread { runCatching { Engine.of(context).verbs.firstOrNull { it.name == "$g.stop" }?.run?.invoke(JSONObject()) } }.start() }
        spinner?.cancel(); spinner = null
    }

    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); stop() }

    // ---- Loading ------------------------------------------------------------------

    private var spinner: ValueAnimator? = null

    fun loading(scan: Boolean = false) {
        removeAllViews()
        val line = Sliding(context, strands)
        addView(line, LayoutParams(-1, context.dp(4f).toInt()).apply { topMargin = dp(10); bottomMargin = dp(10) })
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val note = small(if (scan) "Looking around…" else "Asking…")
        row.addView(note, LayoutParams(0, -2, 1f))
        row.addView(pill("Cancel") { stop(); failed("Cancelled") })
        addView(row)
        val began = SystemClock.uptimeMillis()
        spinner = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener {
                line.at = it.animatedValue as Float; line.invalidate()
                val s = (SystemClock.uptimeMillis() - began) / 1000
                if (s >= 2) note.text = (if (scan) "Looking around… " else "Still asking… ") + "${s}s"
            }
            start()
        }
    }

    fun failed(msg: String) {
        spinner?.cancel(); spinner = null
        removeAllViews()
        addView(TextView(context).apply { text = msg; textSize = 15f; setTextColor(look.ink); setPadding(0, dp(8), 0, dp(8)) })
        onFailed?.invoke(msg)
    }

    // ---- Answers ------------------------------------------------------------------

    fun show(verb: String, value: Any?) {
        spinner?.cancel(); spinner = null
        verbName = verb
        val p = Picture.of(verb, value, hint).let { if (prefer.isNotEmpty()) it.asKind(if (prefer == "nearby" && "nearby" !in it.views) "rings" else prefer) else it }
        picture = p
        draw(p)
        onShown?.invoke(p.says, value, p.place)
    }

    private fun draw(p: Picture) {
        removeAllViews()
        kind = p.kind
        val shown = p.views.filter { it != "raw" || p.views.size > 1 }
        if (shown.size > 1 && !compact) addView(tabs(shown, p.kind) { k -> picture?.let { draw(it.asKind(k)); onPicked?.invoke(k) } }, LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        addView(body(p), LayoutParams(-1, if (fill) -1 else -2))
    }

    private fun body(p: Picture): View = when (p.kind) {
        "readout" -> column(big(Picture.say(p.number) + if (p.unit.isNotEmpty()) " ${p.unit}" else "").apply { if (compact) setTextIsSelectable(false) }, small(Picture.words(p.field.ifEmpty { "value" })))
        "trace" -> column(Spark(context, look, strands).also { s -> p.series.takeLast(40).forEach { v -> s.set(JSONObject().put("value", v)) { it } } }.let { sized(it, 64) },
            small("${p.series.size} readings · low ${Picture.say(p.series.min())} · high ${Picture.say(p.series.max())}"))
        "plot", "bars" -> bars(p)
        "nearby", "rings" -> rings(p.marks.map { it.item }, p.rings)
        "chart" -> column(OverTime(context, look, strands, p.marks.mapNotNull { m -> m.value?.let { v -> Picture.whenOf(m.item.opt(p.time))?.let { it to v } } }, p.unit)
            .let { if (fill) it.apply { layoutParams = LayoutParams(-1, 0, 1f) } else it })
        "meters" -> bars(p)
        "board" -> board(p)
        "table" -> table(p)
        "place" -> place(p)
        "fields" -> fields(p.fields)
        "raw" -> raw(p.raw)
        else -> small(p.says)
    }

    // Things around a centre (Rings), with a key for its colours and its line.
    fun rings(items: List<JSONObject>, props: JSONObject): View {
        val r = Rings(context, look, strands, if (compact) 3 else 6).apply { set(items, props) }
        val parts = mutableListOf<View>(if (fill) r.apply { layoutParams = LayoutParams(-1, 0, 1f) } else r)
        if (r.kinds.isNotEmpty()) parts += TextView(context).apply {
            val b = android.text.SpannableStringBuilder()
            r.kinds.forEach { k ->
                val at = b.length; b.append("● "); b.setSpan(android.text.style.ForegroundColorSpan(r.colourOf(k)), at, at + 1, 0)
                b.append(if (k.length <= 3 && runCatching { android.graphics.Color.parseColor(k) }.isFailure) k.uppercase() else Picture.words(k)).append("   ")
            }
            text = b; textSize = 12f; setTextColor(look.soft); maxLines = if (compact) 1 else 2; ellipsize = TextUtils.TruncateAt.END
        }
        if (r.caption.isNotEmpty()) parts += small(r.caption).apply { if (compact) { maxLines = 1; ellipsize = TextUtils.TruncateAt.END } }
        return column(*parts.toTypedArray())
    }

    // Rows of label, bar and reading; a plot's signals scale from -100 to -30 dBm.
    private fun bars(p: Picture): View {
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        val vals = p.marks.mapNotNull { it.value }
        val lo = if (p.unit == "dBm") -100.0 else if (p.unit == "%") 0.0 else (vals.minOrNull() ?: 0.0).coerceAtMost(0.0)
        val hi = if (p.unit == "dBm") -30.0 else if (p.unit == "%") 100.0 else (vals.maxOrNull() ?: 1.0)
        p.marks.take(rows).forEachIndexed { i, m ->
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            row.addView(TextView(context).apply { text = m.label.ifEmpty { "–" }; textSize = 14f; setTextColor(look.ink); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LayoutParams(0, -2, 0.42f))
            row.addView(Bar(context, look).apply { level = (((m.value ?: lo) - lo) / (hi - lo).coerceAtLeast(1e-9)).toFloat().coerceIn(0.03f, 1f) }, LayoutParams(0, dp(8), 0.42f).apply { marginStart = dp(8); marginEnd = dp(8) })
            row.addView(TextView(context).apply { text = m.value?.let { Picture.say(it) + if (p.unit.isNotEmpty()) " ${p.unit}" else "" } ?: m.state.orEmpty(); textSize = 13f; setTextColor(look.soft); gravity = Gravity.END; maxLines = 1 }, LayoutParams(0, -2, 0.2f))
            if (!compact) row.setOnClickListener { detail(col, i, m) }
            col.addView(row, LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(if (compact) 7 else 10) })
        }
        if (p.marks.size > rows) col.addView(small("and ${p.marks.size - rows} more"), LayoutParams(-1, -2).apply { topMargin = dp(if (compact) 6 else 10) })
        return col
    }

    // States as tiles with a dot: all-is-well green, anything else the warm strand.
    private fun board(p: Picture): View {
        val g = GridLayout(context).apply { columnCount = 2 }
        p.marks.take(if (compact) rows * 2 else 24).forEachIndexed { i, m ->
            val ok = m.state == p.good
            val t = LinearLayout(context).apply {
                orientation = VERTICAL; val c = dp(12); setPadding(c, c, c, c)
                background = GradientDrawable().apply { cornerRadius = context.dp(16f); setColor(Wash.alpha(look.ink, 0.05f)) }
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(View(context).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (ok) 0xFF22A06B.toInt() else strands.last()) } }, LayoutParams(dp(10), dp(10)))
                    addView(TextView(context).apply { text = m.state ?: "–"; textSize = 13f; setTextColor(look.soft); setPadding(dp(6), 0, 0, 0) })
                })
                addView(TextView(context).apply { text = m.label; textSize = 15f; setTextColor(look.ink); maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(4), 0, 0) })
            }
            g.addView(t, GridLayout.LayoutParams(GridLayout.spec(i / 2), GridLayout.spec(i % 2, 1f)).apply {
                width = 0; setMargins(if (i % 2 == 0) 0 else dp(5), if (i < 2) 0 else dp(10), if (i % 2 == 0) dp(5) else 0, 0)
            })
        }
        return g
    }

    // A row per item: its name, then two of its other fields; tap for all of them.
    private fun table(p: Picture): View {
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        if (p.marks.isEmpty()) return small(p.says)
        if (p.marks.all { it.item.optString("link").startsWith("https://") || it.item.optString("image").startsWith("https://") }) return stories(p)
        p.marks.take(if (compact) rows else 40).forEachIndexed { i, m ->
            val rest = m.item.keys().asSequence().filter { k -> m.item.optString(k) != m.label && m.item.opt(k) !is JSONObject && m.item.opt(k) !is JSONArray }.take(2)
                .joinToString(" · ") { k -> "${Picture.words(k).lowercase()} ${Picture.say(m.item.opt(k))}" }
            val row = LinearLayout(context).apply {
                orientation = VERTICAL
                addView(TextView(context).apply { text = m.label.ifEmpty { "Item ${i + 1}" }; textSize = 15f; setTextColor(look.ink); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                if (rest.isNotEmpty()) addView(TextView(context).apply { text = rest; textSize = 13f; setTextColor(look.soft); maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            }
            if (!compact) row.setOnClickListener { detail(col, i, m) }
            col.addView(row, LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(if (compact) 8 else 12) })
        }
        val cut = if (compact) rows else 40
        if (p.marks.size > cut) col.addView(small("and ${p.marks.size - cut} more"), LayoutParams(-1, -2).apply { topMargin = dp(if (compact) 6 else 10) })
        return col
    }

    // Things to read (a feed's stories, a site's tasks), as cards: the first
    // with a picture leads, big; the rest are rows with the picture beside the
    // words. A tap opens the story. On a home widget: rows only, nothing to tap.
    private fun stories(p: Picture): View {
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        val cut = if (compact) rows else 40
        p.marks.take(cut).forEachIndexed { i, m ->
            val o = m.item
            val image = o.optString("image").takeIf { it.startsWith("https://") }
            val about = o.optString("summary").ifEmpty { null }?.takeIf { it != m.label }
            val meta = listOfNotNull(o.optString("source").ifEmpty { o.optString("where") }.ifEmpty { null }, ago(o.optString("when")), o.optString("due").ifEmpty { null }?.let { "due $it" }).joinToString(" · ")
            val lead = i == 0 && image != null && !compact
            fun title() = TextView(context).apply {
                text = m.label.ifEmpty { "Item ${i + 1}" }; setTextColor(look.ink); ellipsize = TextUtils.TruncateAt.END
                textSize = if (lead) 19f else 15f; maxLines = if (lead) 3 else if (compact) 2 else 3
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setLineSpacing(0f, 1.1f)
            }
            fun metaView() = TextView(context).apply { text = meta; textSize = 12f; setTextColor(look.soft); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(4), 0, 0) }
            val card: View = if (lead) LinearLayout(context).apply {
                orientation = VERTICAL
                val w = resources.displayMetrics.widthPixels
                addView(picture(image!!, w), LayoutParams(-1, (w - dp(48)) * 9 / 16).apply { bottomMargin = dp(10) })
                addView(title())
                about?.let { addView(TextView(context).apply { text = it; textSize = 14f; setTextColor(look.soft); maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(4), 0, 0); setLineSpacing(0f, 1.1f) }) }
                if (meta.isNotEmpty()) addView(metaView())
            } else LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(title())
                    if (image == null && !compact) about?.let { addView(TextView(context).apply { text = it; textSize = 13f; setTextColor(look.soft); maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(2), 0, 0) }) }
                    if (meta.isNotEmpty()) addView(metaView())
                }, LayoutParams(0, -2, 1f))
                image?.let { u ->
                    val (tw, th) = if (compact) dp(64) to dp(48) else dp(104) to dp(72)
                    addView(picture(u, tw), LayoutParams(tw, th).apply { leftMargin = dp(12) })
                }
            }
            if (!compact) card.setOnClickListener { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(o.optString("link"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            if (i > 0) col.addView(View(context).apply { setBackgroundColor(Wash.alpha(look.ink, 0.07f)) }, LayoutParams(-1, 1).apply { topMargin = dp(if (compact) 7 else 12); bottomMargin = dp(if (compact) 7 else 12) })
            col.addView(card, LayoutParams(-1, -2))
        }
        if (p.marks.size > cut) col.addView(small("and ${p.marks.size - cut} more"), LayoutParams(-1, -2).apply { topMargin = dp(if (compact) 6 else 10) })
        return col
    }

    // A story's picture: a soft tinted block straight away, the picture fading
    // in when it comes; if it never does, the block goes.
    private fun picture(url: String, w: Int) = android.widget.ImageView(context).apply {
        scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        background = GradientDrawable().apply { cornerRadius = context.dp(14f); setColor(Wash.alpha(look.ink, 0.06f)) }
        clipToOutline = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val hit = casa.cassidy.boldly.Pictures.cached(url, w)
        if (hit != null) setImageBitmap(hit) else {
            alpha = 0.6f
            casa.cassidy.boldly.Pictures.load(context, url, w) { b ->
                if (b == null) visibility = GONE else { setImageBitmap(b); animate().alpha(1f).setDuration(180).start() }
            }
        }
    }

    // "5 min ago", "3 h ago", "2 days ago"; null without a readable time.
    private fun ago(iso: String): String? {
        val t = runCatching { java.time.Instant.parse(iso) }.getOrNull() ?: return null
        val m = java.time.Duration.between(t, java.time.Instant.now()).toMinutes()
        return when { m < 1 -> "just now"; m < 60 -> "$m min ago"; m < 48 * 60 -> "${m / 60} h ago"; else -> "${m / (24 * 60)} days ago" }
    }

    // One item's every field, opened under its row (tap again to close).
    private fun detail(col: LinearLayout, i: Int, m: Picture.Mark) {
        val key = "open-$i"
        col.findViewWithTag<View>(key)?.let { col.removeView(it); return }
        val row = (0 until col.childCount).map { col.getChildAt(it) }.filter { it.tag == null }.getOrNull(i) ?: return
        val keys = m.item.keys().asSequence().toList()
        val f = fields(keys.map { Picture.words(it) to Picture.say(m.item.get(it)) }).apply { tag = key; setPadding(dp(12), dp(8), 0, dp(4)) }
        // Anything with a place (an event's where, a shop's address) can be gone to.
        casa.cassidy.boldly.MapChips.whereOf(m.item)?.let { w -> f.addView(mapRow(w), LayoutParams(-1, -2).apply { topMargin = dp(10) }) }
        col.addView(f, col.indexOfChild(row) + 1)
    }

    // A place: where, how sure, then Directions and Open in maps, handed to
    // the map app (no map tiles: they'd tell a server where you are).
    // Where the phone is gets no Directions: it's already there.
    private fun place(p: Picture): View {
        val o = p.place ?: return fields(p.fields)
        val lat = o.optDouble("lat"); val lon = o.optDouble("lon")
        val name = p.fields.firstOrNull { it.first in setOf("Name", "Title") }?.second.orEmpty()
        return column(
            big("%.5f, %.5f".format(lat, lon)).apply { textSize = 26f },
            small(if (o.has("accuracy")) "Within ${o.optInt("accuracy")} m" else "Accuracy unknown"),
            fields(p.fields.drop(if (o.has("accuracy")) 3 else 2)),
            if (compact) View(context) else mapRow(casa.cassidy.boldly.Maps.Where(lat, lon, "", name), directions = verbName != "location.get"),
        )
    }

    // Directions and Open in maps under a place, with a line saying what opened.
    private fun mapRow(w: casa.cassidy.boldly.Maps.Where, directions: Boolean = true): View {
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        val said = small("").apply { visibility = GONE; setPadding(0, dp(6), 0, 0) }
        val row = LinearLayout(context)
        casa.cassidy.boldly.MapChips.fill(row, w, "card", { label, tap, hold ->
            pill(label, tap).apply {
                hold?.let { h -> setOnLongClickListener { h(); true } }
                layoutParams = LayoutParams(-2, -2).apply { marginEnd = dp(8) }
            }
        }) { line -> said.text = line; said.visibility = VISIBLE }
        if (!directions) row.removeViewAt(0)
        col.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(row) })
        col.addView(said)
        return col
    }

    private fun fields(fs: List<Pair<String, String>>): LinearLayout {
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        fs.take(if (compact) rows else 40).forEachIndexed { i, (k, v) ->
            col.addView(LinearLayout(context).apply {
                if (k.isNotEmpty()) addView(TextView(context).apply { text = Picture.words(k); textSize = 13f; setTextColor(look.soft); maxLines = if (compact) 1 else 2 }, LayoutParams(0, -2, 0.38f))
                addView(TextView(context).apply { text = v; textSize = 15f; setTextColor(look.ink); if (compact) { maxLines = 1; ellipsize = TextUtils.TruncateAt.END } else setTextIsSelectable(true) }, LayoutParams(0, -2, 0.62f))
            }, LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(if (compact) 5 else 8) })
        }
        return col
    }

    private fun raw(s: String) = HorizontalScrollView(context).apply {
        addView(TextView(context).apply {
            text = s.take(20000); textSize = 12f; typeface = Typeface.MONOSPACE; setTextColor(look.ink); setTextIsSelectable(true)
        })
    }

    // ---- Live streams ------------------------------------------------------------

    // <group>.watch once through the engine, then <group>.take four times a second, drawn in place.
    private fun watch(group: String, params: JSONObject, cause: String) {
        loading()
        live = group
        val lens = Lens()
        val raw = JSONObject()
        val parts = LiveParts(group)
        val t = Thread {
            val r = Engine.of(context).run("$group.watch", params, cause)
            if (!r.ok) { main.post { live = null; failed(r.error ?: "Not done") }; return@Thread }
            main.post { spinner?.cancel(); spinner = null; removeAllViews(); addView(parts.view, LayoutParams(-1, -2)) }
            val take = Engine.of(context).verbs.firstOrNull { it.name == "$group.take" } ?: return@Thread
            while (live == group && !Thread.currentThread().isInterrupted) {
                val got = runCatching { take.run(JSONObject()) as? JSONObject }.getOrNull()
                if (got != null) main.post { if (live == group) parts.update(got, lens, raw) }
                try { Thread.sleep(250) } catch (_: InterruptedException) { break }
            }
        }
        worker = t; t.start()
    }

    // What a live stream looks like: sensors as a reading and chart each,
    // sound as level, note and bands, Bluetooth as signal rows, satellites as a sky.
    private inner class LiveParts(val group: String) {
        val view = LinearLayout(context).apply { orientation = VERTICAL }
        private val body = LinearLayout(context).apply { orientation = VERTICAL }
        private val sensors = HashMap<String, Triple<TextView, Chart, TextView>>()
        private var dial: Dial? = null; private var note: TextView? = null; private var bands: Bars? = null
        private var sky: Radar? = null; private var count: TextView? = null
        private var said = false

        init {
            view.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(View(context).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(strands.last()) } }, LayoutParams(dp(8), dp(8)))
                    addView(small("Live").apply { setPadding(dp(6), 0, 0, 0) })
                }, LayoutParams(0, -2, 1f))
                addView(pill("Stop") { stop(); onFailed?.invoke("Stopped") ; addView(small("Stopped"), 0) })
            }, LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            view.addView(body, LayoutParams(-1, -2))
        }

        fun update(got: JSONObject, lens: Lens, raw: JSONObject) {
            when (group) {
                "sensors" -> got.optJSONObject("streams")?.let { s ->
                    s.keys().forEach { name ->
                        val st = s.getJSONObject(name); val rows = st.optJSONArray("samples") ?: return@forEach
                        val last = rows.optJSONArray(rows.length() - 1) ?: return@forEach
                        val v = if (last.length() > 2) sqrt((1 until last.length()).sumOf { last.optDouble(it) * last.optDouble(it) }) else last.optDouble(1)
                        val (big, chart, _) = sensors.getOrPut(name) {
                            val b = big("").apply { textSize = 30f }; val c = Chart(context, look, strands); val l = small(Picture.words(name) + if (st.optString("unit").isNotEmpty()) " · ${st.optString("unit")}" else "")
                            body.addView(column(l, b, sized(c, 90)), LayoutParams(-1, -2).apply { if (body.childCount > 0) topMargin = dp(14) })
                            Triple(b, c, l)
                        }
                        big.text = Picture.say(Math.round(v * 10) / 10.0)
                        chart.set(JSONObject().put("value", v).put("seconds", 10)) { it }
                    }
                    once("Watching ${sensors.size} sensors")
                }
                "sound" -> {
                    raw.put("mic", got)
                    if (dial == null) {
                        dial = Dial(context, look, strands); note = big("").apply { textSize = 28f }; bands = Bars(context, look, strands)
                        body.addView(dial); body.addView(note); body.addView(sized(bands!!, 110))
                    }
                    val loud = lens.make(JSONObject().put("from", "mic").put("do", "loud"), "loud", raw, JSONObject(), JSONObject())
                    val n = lens.make(JSONObject().put("from", "mic").put("do", "note"), "note", raw, JSONObject(), JSONObject())
                    val hz = lens.make(JSONObject().put("from", "mic").put("do", "pitch"), "pitch", raw, JSONObject(), JSONObject())
                    val b = lens.make(JSONObject().put("from", "mic").put("do", "bands"), "bands", raw, JSONObject(), JSONObject())
                    if (loud != null) dial!!.set(JSONObject().put("value", loud).put("min", -90).put("max", 0).put("unit", "dBFS")) { it }
                    if (n != null) note!!.text = "$n · $hz Hz"
                    if (b != null) bands!!.set(JSONObject().put("values", b)) { it }
                    once("Listening to the room")
                }
                "bluetooth" -> {
                    val p = Picture.of("bluetooth.scan", JSONObject().put("devices", got.optJSONArray("devices") ?: JSONArray()))
                    body.removeAllViews(); body.addView(small(p.says)); body.addView(bars(p), LayoutParams(-1, -2).apply { topMargin = dp(10) })
                    once(p.says)
                }
                "location" -> {
                    raw.put("sky", got)
                    if (sky == null) { sky = Radar(context, look, strands); count = small(""); body.addView(sky); body.addView(count) }
                    val s = lens.make(JSONObject().put("from", "sky").put("do", "sky"), "sky", raw, JSONObject(), JSONObject()) as? JSONArray ?: JSONArray()
                    sky!!.set(JSONObject().put("items", s).put("sky", true)) { it }
                    val strong = (0 until s.length()).count { s.optJSONObject(it)?.optBoolean("strong") == true }
                    val fix = got.optJSONArray("fixes")?.let { it.optJSONObject(it.length() - 1) }
                    count!!.text = "${s.length()} satellites, $strong heard clearly" + (fix?.let { " · %.4f, %.4f".format(it.optDouble("lat"), it.optDouble("lon")) } ?: "")
                    once(count!!.text.toString())
                }
                else -> { body.removeAllViews(); body.addView(body(Picture.of("$group.take", got))) }
            }
        }

        private fun once(says: String) { if (!said) { said = true; onShown?.invoke(says, null, null) } }
    }

    // ---- Small parts ---------------------------------------------------------------

    private fun tabs(kinds: List<String>, on: String, pick: (String) -> Unit) = LinearLayout(context).apply {
        kinds.forEach { k ->
            addView(TextView(context).apply {
                text = viewName(k)
                textSize = 13f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(if (k == on) look.ink else look.soft)
                val h = dp(12); setPadding(h, dp(6), h, dp(6))
                if (k == on) background = GradientDrawable().apply { cornerRadius = context.dp(16f); setColor(Wash.alpha(look.ink, 0.08f)) }
                setOnClickListener { if (k != on) pick(k) }
            })
        }
    }

    private fun column(vararg vs: View) = LinearLayout(context).apply {
        orientation = VERTICAL
        vs.forEachIndexed { i, v -> addView(v, (v.layoutParams as? LayoutParams) ?: LayoutParams(-1, -2).apply { if (i > 0) topMargin = dp(6) }) }
    }

    private fun sized(v: View, h: Int) = v.apply { layoutParams = LayoutParams(-1, dp(h)).apply { topMargin = dp(6) } }

    private fun big(t: String) = TextView(context).apply {
        text = t; textSize = 40f; setTextColor(look.ink); includeFontPadding = false
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); setTextIsSelectable(true)
    }

    private fun small(t: String) = TextView(context).apply { text = t; textSize = 13f; setTextColor(look.soft) }

    private fun pill(label: String, tap: () -> Unit) = TextView(context).apply {
        text = label; textSize = 14f; gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setTextColor(look.accent)
        val h = dp(14); setPadding(h, dp(8), h, dp(8)); minHeight = dp(40)
        background = GradientDrawable().apply { cornerRadius = context.dp(20f); setColor(Wash.alpha(look.accent, 0.12f)) }
        setOnClickListener { tap() }
    }

    private fun dp(v: Int) = context.dp(v.toFloat()).toInt()

    companion object {
        // A view's name on screen.
        fun viewName(k: String) = mapOf("plot" to "Signal", "bars" to "Bars", "meters" to "Meters", "board" to "Board", "table" to "List", "trace" to "Trace",
            "readout" to "Number", "place" to "Place", "fields" to "Details", "raw" to "Raw", "nearby" to "Nearby", "rings" to "Rings", "chart" to "Over time")[k] ?: k

        private fun night(c: Context) = (c.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }
}

// The line that slides while an answer is on its way, in the strands' colours.
@SuppressLint("ViewConstructor")
private class Sliding(context: Context, private val strands: IntArray) : View(context) {
    var at = 0f
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val r = h / 2
        track.color = Wash.alpha(strands.first(), 0.15f)
        c.drawRoundRect(0f, 0f, w, h, r, r, track)
        val seg = w * 0.35f; val x = -seg + (w + seg) * at
        paint.shader = LinearGradient(x, 0f, x + seg, 0f, strands, null, Shader.TileMode.CLAMP)
        c.drawRoundRect(x.coerceAtLeast(0f), 0f, (x + seg).coerceAtMost(w), h, r, r, paint)
    }
}
