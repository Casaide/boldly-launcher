package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import casa.cassidy.boldly.kit.OverTime
import casa.cassidy.boldly.kit.Picture
import casa.cassidy.boldly.kit.ResultView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

// A reading on home: one capability that only reads (Radio status,
// Bluetooth nearby, battery), drawn the way the person picked, as a widget.
// It is a plain file like any widget, widgets/<name>.cue:
//
//   title: "Radio status"
//   reading: {call: "ekho.lora.status", with: {}, view: "fields", every: "15m"}
//
// It reads again only while home is on screen and the last answer is older
// than `every`, one reading at a time, so it costs nothing in a pocket. The
// last answer is kept (filesDir/boldly-readings) and shown with its age.
object Readings {
    val work = Executors.newSingleThreadExecutor()
    private val running = java.util.Collections.synchronizedSet(HashSet<String>())

    // How often, as "30s", "15m", "2h"; scans that take a while default to
    // half an hour, everything else a quarter. Never more than once a minute.
    fun every(spec: JSONObject): Long {
        val r = spec.optJSONObject("reading") ?: return 15 * 60_000L
        val m = Regex("^\\s*(\\d+(?:\\.\\d+)?)\\s*([smhd]?)\\s*$").find(r.optString("every"))
        val ms = m?.let { val n = it.groupValues[1].toDouble(); (n * when (it.groupValues[2]) { "s" -> 1_000; "h" -> 3_600_000; "d" -> 86_400_000; else -> 60_000 }).toLong() }
        return (ms ?: if (slow(r.optString("call"))) 30 * 60_000L else 15 * 60_000L).coerceAtLeast(60_000L)
    }

    private fun slow(call: String) = call.endsWith(".scan") || call.endsWith(".listen") || call.endsWith(".echo")

    // The size a view needs on the four-column grid: a number is small,
    // pictures and lists take the width.
    fun size(kind: String): Pair<Int, Int> = when (kind) {
        "readout" -> 2 to 2
        "nearby", "rings" -> 4 to 3
        else -> 4 to 2
    }

    // Writes widgets/<name>.cue for a reading (off the main thread) and
    // returns the home item to insert. `value`: the answer already on
    // screen, kept so the widget shows it at once.
    fun add(act: HomeActivity, call: String, with: JSONObject, view: String, title: String, value: Any? = null): JSONObject {
        val base = title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "reading" }.take(28)
        var name = base; var n = 2
        while (act.folder.file("widgets/$name").exists()) name = "$base-${n++}"
        val spec = JSONObject().put("title", title)
            .put("reading", JSONObject().put("call", call).put("with", with).put("view", view).put("every", if (slow(call)) "30m" else "15m"))
        val notes = mapOf(
            "title" to "// A reading on home, made with Add to home. Change how it looks with view.",
            "reading.view>" to "// or: table, chart, plot, rings, nearby, bars, meters, board, readout, place, fields",
            "reading.every>" to "// reads again this often, only while home is on screen",
        )
        val f = File(act.folder.dir, "widgets/$name.cue")
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, ".$name.cue.tmp")
        tmp.writeText(Cue.write(spec, notes)); tmp.renameTo(f)
        forget(act, name)
        if (value != null) keep(act, name, call, Engine.Result(true, value))
        val (w, h) = size(view)
        return JSONObject().put("widget", name).put("size", JSONArray().put(w).put(h))
    }

    // Changes how a reading on home looks, keeping the rest of its file.
    fun setView(act: HomeActivity, name: String, view: String) {
        val f = act.folder.file("widgets/$name")
        val text = runCatching { f.readText() }.getOrNull() ?: return
        val spec = runCatching { Cue.parse(text) }.getOrNull() ?: return
        spec.optJSONObject("reading")?.put("view", view) ?: return
        val tmp = File(f.parentFile, ".${f.name}.tmp")
        tmp.writeText(Cue.write(spec, Cue.notes(text))); tmp.renameTo(f)
    }

    // ---- The last answer -------------------------------------------------

    class Kept(val at: Long, val ok: Boolean, val value: Any?, val error: String?, val denied: Boolean, val history: JSONArray)

    private fun dir(act: HomeActivity) = File(act.filesDir, "boldly-readings").apply { mkdirs() }

    fun kept(act: HomeActivity, name: String): Kept? = runCatching {
        val o = JSONObject(File(dir(act), "$name.json").readText())
        Kept(o.optLong("at"), o.optBoolean("ok"), o.opt("value"), o.optString("error").ifEmpty { null }, o.optBoolean("denied"), o.optJSONArray("history") ?: JSONArray())
    }.getOrNull()

    // Keeps an answer; a single number also joins its history (the last 48),
    // so a number on home can show how it has moved.
    private fun keep(act: HomeActivity, name: String, call: String, r: Engine.Result) {
        val was = kept(act, name)
        val now = System.currentTimeMillis()
        val history = was?.history ?: JSONArray()
        if (r.ok) Picture.of(call, r.value).number?.let { history.put(JSONArray().put(now).put(it)) }
        while (history.length() > 48) history.remove(0)
        val o = JSONObject().put("at", now).put("ok", r.ok).put("history", history)
        // A failed read keeps showing the last good answer, marked old.
        if (r.ok) o.put("value", r.value ?: JSONObject.NULL) else { was?.value?.let { o.put("value", it) }; o.put("error", r.error ?: "Couldn't read it"); o.put("denied", r.denied) }
        runCatching { File(dir(act), "$name.json").writeText(o.toString()) }
    }

    // Reads it now in the background, unless it already is. cause "reading"
    // never asks (nobody may be looking); a tap reads with cause "widget".
    fun read(act: HomeActivity, name: String, call: String, with: JSONObject, cause: String, done: () -> Unit) {
        if (!running.add(name)) return
        work.execute {
            try {
                val r = act.engine.run(call, with, cause)
                keep(act, name, call, r)
            } finally {
                running.remove(name)
                act.main.post(done)
            }
        }
    }

    fun forget(act: HomeActivity, name: String) = File(dir(act), "$name.json").delete()

    fun age(ms: Long): String {
        val m = ms / 60_000
        return when {
            m < 1 -> "just now"
            m < 60 -> "$m min ago"
            m < 48 * 60 -> "${m / 60} h ago"
            else -> "${m / 1440} days ago"
        }
    }
}

// A reading's widget: its title and how old the answer is, then the answer
// in the picked view, small. A tap opens the whole answer in the result card.
@SuppressLint("ViewConstructor")
class ReadingWidget(private val act: HomeActivity, val name: String, spec: JSONObject, private val render: WidgetRender) : LinearLayout(act) {
    private val look = act.setup.look
    private val reading = spec.optJSONObject("reading") ?: JSONObject()
    val call: String = reading.optString("call")
    val with: JSONObject = reading.optJSONObject("with") ?: JSONObject()
    // A view's name, or a view tree of its own (parts reading the answer at /reading).
    private val tree: JSONObject? = reading.optJSONObject("view")
    val view: String = if (tree != null) "" else reading.optString("view")
    val custom get() = tree != null
    val title: String = spec.optString("title").ifEmpty { act.engine.title(call) }
    private val every = Readings.every(spec)
    private val verb = act.engine.verb(call)
    private val colour = verb?.let { Color.parseColor(act.engine.groupOf(it.entity).colour) } ?: look.accent
    private val ageText = TextView(act).apply { textSize = 11f; setTextColor(look.soft); maxLines = 1 }
    private val body = FrameLayout(act)
    private val head: LinearLayout
    private var drawnAt = -1L
    private var rows = 3

    init {
        orientation = VERTICAL
        val p = act.dp(14f).toInt()
        setPadding(p, act.dp(10f).toInt(), p, act.dp(12f).toInt())
        background = GradientDrawable().apply {
            cornerRadius = act.dp(22f); setColor(look.glass)
            if (look.dark) setStroke(act.dp(1f).toInt(), Wash.alpha(look.ink, 0.10f))
        }
        elevation = act.dp(1f)
        head = LinearLayout(act).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(act.capabilityIcon(verb?.glyph ?: "routine", colour), LayoutParams(act.dp(20f).toInt(), act.dp(20f).toInt()).apply { marginEnd = act.dp(8f).toInt() })
            addView(TextView(act).apply {
                text = title.uppercase(); textSize = 11f; setTextColor(colour); letterSpacing = 0.12f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }, LayoutParams(0, -2, 1f))
            addView(ageText)
        }
        addView(head, LayoutParams(-1, -2).apply { bottomMargin = act.dp(8f).toInt() })
        addView(body, LayoutParams(-1, 0, 1f))
        show()
    }

    // On a page it isn't given a height: a list's rows decide, a picture gets a fixed one.
    override fun onMeasure(w: Int, h: Int) {
        if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) return super.onMeasure(w, h)
        val (_, cells) = Readings.size(view)
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(act.dp(90f * cells).toInt(), MeasureSpec.EXACTLY))
    }

    // Rows that fit the height it got, drawn again when that changes.
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        // Narrow (two columns): the title gets the whole line, the age goes under the answer.
        val narrow = w < act.dp(220f)
        if (narrow != (ageText.parent !== head)) post {
            (ageText.parent as? android.view.ViewGroup)?.removeView(ageText)
            if (narrow) addView(ageText) else head.addView(ageText)
        }
        val fit = ((h - act.dp(48f)) / act.dp(27f)).toInt().coerceIn(1, 12)
        if (fit != rows) { rows = fit; drawnAt = -1L; post { show() } }
    }

    // Put on home (or home drawn again): read now if it's old, not at the next minute.
    override fun onAttachedToWindow() { super.onAttachedToWindow(); postDelayed({ refresh() }, 600) }

    // Draws the kept answer (when it changed) and reads again when it's old
    // and home is on screen.
    fun refresh() {
        show()
        val k = Readings.kept(act, name)
        val old = k == null || System.currentTimeMillis() - k.at > every
        if (old && isAttachedToWindow && isShown && act.hasWindowFocus() && k?.denied != true) Readings.read(act, name, call, with, "reading") { show() }
    }

    // A tap: the whole answer, read fresh, in the view picked here.
    fun open() {
        if (Readings.kept(act, name)?.denied == true) {
            Readings.read(act, name, call, with, "widget") { refresh() }
            return
        }
        act.openReading(call, with, view, title, name)
    }

    private fun show() {
        val k = Readings.kept(act, name)
        val now = System.currentTimeMillis()
        ageText.text = when {
            k == null -> ""
            !k.ok && k.denied -> "needs your OK"
            !k.ok -> "couldn't read · " + Readings.age(now - k.at)
            else -> Readings.age(now - k.at)
        }
        ageText.setTextColor(if (k != null && (!k.ok || now - k.at > every * 3)) Wash.blend(look.soft, Color.parseColor("#E0603A"), 0.7f) else look.soft)
        if (k?.at == drawnAt) return
        drawnAt = k?.at ?: 0L
        body.removeAllViews()
        when {
            k == null -> body.addView(note("Reading…"))
            k.value == null && k.denied -> body.addView(note("Tap to let Boldly read this"))
            k.value == null -> body.addView(note(k.error ?: "Couldn't read it. Tap to try again."))
            else -> body.addView(draw(k), FrameLayout.LayoutParams(-1, -1))
        }
    }

    private fun draw(k: Readings.Kept): View {
        if (tree != null) return render.build(tree, JSONObject().put("reading", k.value ?: JSONObject.NULL))
        val p = Picture.of(call, k.value).asKind(view)
        // A number shows how it has moved since it was put on home.
        if (p.kind == "readout" && k.history.length() >= 3) {
            val pts = (0 until k.history.length()).mapNotNull { i -> k.history.optJSONArray(i)?.let { it.optLong(0) to it.optDouble(1) } }
            return LinearLayout(act).apply {
                orientation = VERTICAL
                addView(TextView(act).apply {
                    text = Picture.say(p.number) + if (p.unit.isNotEmpty()) " ${p.unit}" else ""; textSize = 30f; setTextColor(look.ink); includeFontPadding = false
                    typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                })
                addView(OverTime(act, look, Wash.colours(act.setup), pts, p.unit), LayoutParams(-1, 0, 1f).apply { topMargin = act.dp(4f).toInt() })
            }
        }
        return ResultView(act, look, Wash.colours(act.setup)).apply {
            // A list's rows take two lines each.
            compact = true; fill = true; rows = if (p.kind == "table") (this@ReadingWidget.rows * 27 / 44).coerceAtLeast(1) else this@ReadingWidget.rows; prefer = view
            show(call, k.value)
        }
    }

    private fun note(t: String) = TextView(act).apply { text = t; textSize = 14f; setTextColor(look.soft) }
}
