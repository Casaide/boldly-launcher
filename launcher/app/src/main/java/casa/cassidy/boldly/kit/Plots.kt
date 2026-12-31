package casa.cassidy.boldly.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import casa.cassidy.boldly.Look
import casa.cassidy.boldly.Wash
import casa.cassidy.boldly.dp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// Still pictures of an answer, drawn once (no motion, so they cost nothing
// on home): things around you by signal, and a value over time.

// Things around a centre, as dots on rings. Any list can be drawn: what
// sets each dot's ring, its colour, its name and the line under it come
// from props, or from the data's shape when left out (Rings.layout):
//   ring     the field that places it: a number (signal, minutes, metres,
//            steps) or a whole number of steps, each value its own ring
//   near/far the values at the middle and at the edge (default: lowest and highest)
//   steps    true: each whole value gets its own ring (hops 0, 1, 2…)
//   centre   a yes/no field: yes sits in the middle ring ("here")
//   colour   a field of a few kinds (a word, or a list of words: the
//            first colours the dot, a second shows as a ring round it), with a key
//   label    the field naming each dot
//   caption  the line under it; empty for none
//   empty    what it says when the list is empty
// A dot whose ring value is missing sits on the outer ring, hollow, under
// "not known". One phone can't tell direction: angles only spread the dots
// out (in name order), and the default caption says so.
@SuppressLint("ViewConstructor")
class Rings(context: Context, private val look: Look, private val strands: IntArray, private val labels: Int = 6) : View(context) {
    class Dot(val label: String, val at: Float, val ring: Int, val kinds: List<String>, val known: Boolean)
    class Layout(val dots: List<Dot>, val rings: List<String>, val kinds: List<String>, val caption: String, val empty: String)

    private var lay = Layout(emptyList(), emptyList(), emptyList(), "", "")
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(1.2f); color = Wash.alpha(look.ink, 0.12f) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(1.8f) }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = context.dp(11f); color = look.soft; textAlign = Paint.Align.CENTER }
    private val tag = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = context.dp(9.5f); color = Wash.alpha(look.ink, 0.38f); textAlign = Paint.Align.CENTER }
    private val me = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.ink }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = context.dp(9.5f); textAlign = Paint.Align.CENTER; style = Paint.Style.STROKE; strokeWidth = context.dp(3f) }
    private val quiet = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = context.dp(13f); color = look.soft; textAlign = Paint.Align.CENTER }

    fun set(items: List<JSONObject>, props: JSONObject) { lay = layout(items, props); assign(); invalidate() }
    val caption get() = lay.caption
    val kinds get() = lay.kinds
    fun colourOf(kind: String) = colours[kind] ?: look.accent

    // As wide as it's given, and as tall, unless the height is capped (a widget).
    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        val cap = if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(h)
        // Inside a part with words under it, leave them room.
        val room = if (MeasureSpec.getMode(h) == MeasureSpec.AT_MOST) (cap * 0.74f).toInt() else cap
        setMeasuredDimension(width, min(min(width, context.dp(300f).toInt()), room))
    }

    // Each kind keeps its colour whatever else is in the list (by its
    // word, never two the same in one picture); a kind that is a colour's
    // name ("red", "#1E9F6F") is that colour.
    private val colours = HashMap<String, Int>()
    private fun assign() {
        colours.clear()
        val base = intArrayOf(look.accent, strands.last(), 0xFF1E9F6F.toInt(), 0xFF7B5CE6.toInt(), 0xFFE0A030.toInt(), 0xFF0E9AA7.toInt(), 0xFFD04F8A.toInt())
        val used = HashSet<Int>()
        lay.kinds.forEach { k -> runCatching { android.graphics.Color.parseColor(k) }.getOrNull()?.let { colours[k] = it } }
        lay.kinds.filter { it !in colours }.forEach { k ->
            var i = Math.floorMod(k.lowercase().hashCode(), base.size)
            while (i in used && used.size < base.size) i = (i + 1) % base.size
            used += i; colours[k] = base[i]
        }
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = min(cx, cy) - context.dp(14f)
        if (r <= 0) return
        val n = lay.rings.size
        // At least three rings' worth of room, so one ring isn't the whole picture.
        val radius = { k: Int -> r * (k + 1) / maxOf(n, 3) }
        for (k in 0 until (if (n > 0) n else 3)) c.drawCircle(cx, cy, radius(k), ring)
        // Each named ring's name, at its top.
        lay.rings.forEachIndexed { k, t -> if (t.isNotEmpty()) { halo.color = look.card; c.drawText(t, cx, cy - radius(k) - context.dp(3f), halo); c.drawText(t, cx, cy - radius(k) - context.dp(3f), tag) } }
        c.drawCircle(cx, cy, context.dp(4f), me)
        if (lay.dots.isEmpty()) { if (lay.empty.isNotEmpty()) c.drawText(lay.empty, cx, cy + context.dp(22f), quiet); return }
        val shown = lay.dots.take(60)
        // Names for the nearest few; fewer when it's crowded.
        val named = shown.sortedBy { if (it.ring >= 0) it.ring.toFloat() else it.at }.take(if (shown.size > 12) minOf(labels, 3) else labels).toSet()
        // Spread round in name order; on a ring of its own, each ring's dots share it out.
        val byRing = shown.groupBy { it.ring }
        shown.sortedBy { it.label.lowercase() }.forEachIndexed { i, d ->
            val inRing = byRing[d.ring].orEmpty().sortedBy { it.label.lowercase() }
            val a = if (d.ring >= 0 && inRing.size > 0) (inRing.indexOf(d) * 2 * Math.PI / inRing.size) + d.ring * 0.7 - Math.PI / 2 + 0.45 else i * 137.5 * Math.PI / 180 - Math.PI / 2
            val dist = if (d.ring >= 0 && n > 0) radius(d.ring) else d.at * r
            val x = cx + dist * cos(a).toFloat(); val y = cy + dist * sin(a).toFloat()
            val col = if (d.kinds.isNotEmpty()) colourOf(d.kinds[0]) else Wash.blend(strands.first(), strands.last(), 1 - d.at)
            val size = context.dp(if (d in named) 5.5f else 4.2f) * (if (shown.size > 24) 0.8f else 1f)
            if (d.known) { dot.color = col; c.drawCircle(x, y, size, dot) }
            else { edge.color = col; c.drawCircle(x, y, size, edge) }
            // Reached more than one way: a ring round it in the second way's colour.
            if (d.kinds.size > 1) { edge.color = colourOf(d.kinds[1]); c.drawCircle(x, y, size + context.dp(2.5f), edge) }
            if (d in named && d.label.isNotEmpty()) c.drawText(d.label.take(14), x, y - size - context.dp(5f), label)
        }
    }

    companion object {
        private val NAME = listOf("name", "title", "label", "ssid", "alias", "id", "address")
        private val STEPS = listOf("hops", "steps", "jumps")
        private val KIND = listOf("ways", "way", "via", "how", "kind", "type", "band", "network", "line", "group", "source")

        private fun num(v: Any?) = (v as? Number)?.toDouble()
        private fun words(k: String) = Picture.words(k).lowercase()
        private fun kindsOf(v: Any?): List<String> = when (v) {
            is JSONArray -> (0 until v.length()).mapNotNull { v.opt(it) as? String }
            is String -> if (v.isNotEmpty()) listOf(v) else emptyList()
            else -> emptyList()
        }

        // Where each item goes, and the rings, key and caption, from props or the data's shape.
        fun layout(items: List<JSONObject>, props: JSONObject): Layout {
            val keys = items.flatMap { it.keys().asSequence().toList() }.distinct()
            val label = props.optString("label").ifEmpty { NAME.firstOrNull { it in keys } ?: "" }
            val centre = props.optString("centre").ifEmpty { if (items.any { it.opt("here") is Boolean }) "here" else "" }
            val field = props.optString("ring").ifEmpty {
                STEPS.firstOrNull { it in keys } ?: keys.firstOrNull { k -> k != centre && items.count { num(it.opt(k)) != null } * 2 > items.size }.orEmpty()
            }
            val colour = props.optString("colour").ifEmpty {
                KIND.firstOrNull { k -> k in keys && items.flatMap { kindsOf(it.opt(k)) }.distinct().size in 1..6 }.orEmpty()
            }
            val kinds = items.flatMap { kindsOf(it.opt(colour)) }.distinct().sorted()
            val values = items.map { num(it.opt(field)) }
            val known = values.filterNotNull()
            val steps = props.optBoolean("steps", field in STEPS || (known.isNotEmpty() && known.all { it % 1 == 0.0 && it >= 0 } && known.distinct().size <= 5 && field.isNotEmpty() && items.size > known.distinct().size))
            val here = { o: JSONObject -> centre.isNotEmpty() && o.optBoolean(centre) }
            val name = { o: JSONObject -> o.optString(label).takeIf { it.isNotEmpty() && it != "null" } ?: "" }
            val empty = props.optString("empty", "Nothing here right now")
            if (steps) {
                // A ring each: the centre ones, each whole value, then "not known".
                val levels = known.map { it.toInt() }.distinct().sorted()
                val unknown = items.any { !here(it) && num(it.opt(field)) == null }
                val rings = (if (centre.isNotEmpty()) listOf(Picture.words(centre)) else emptyList()) +
                    levels.map { "${it} ${words(field).let { w -> if (it == 1) w.removeSuffix("s") else w }}" } + (if (unknown) listOf("not known") else emptyList())
                val first = if (centre.isNotEmpty()) 1 else 0
                val dots = items.map { o ->
                    val v = num(o.opt(field))?.toInt()
                    val k = when { here(o) -> 0; v != null -> first + levels.indexOf(v); else -> rings.size - 1 }
                    Dot(name(o), k / rings.size.coerceAtLeast(1).toFloat(), k, kindsOf(o.opt(colour)), here(o) || v != null)
                }
                return Layout(dots, rings, kinds, props.optString("caption", "Rings are steps away, not distance or direction."), empty)
            }
            // A number: nearer the middle for `near`, the edge for `far`.
            val near = num(props.opt("near")) ?: known.minOrNull() ?: 0.0
            val far = num(props.opt("far")) ?: known.maxOrNull() ?: 1.0
            val dots = items.map { o ->
                val v = num(o.opt(field))
                val t = if (here(o)) 0f else v?.let { (((it - near) / (far - near).let { d -> if (kotlin.math.abs(d) < 1e-9) 1.0 else d }).toFloat()).coerceIn(0f, 1f) } ?: 1f
                Dot(name(o), 0.16f + 0.84f * t, -1, kindsOf(o.opt(colour)), here(o) || v != null)
            }
            val said = if (field.isEmpty()) "" else "Nearer the middle: ${if (near > far) "higher" else "lower"} ${words(field)}. Not direction."
            return Layout(dots, emptyList(), kinds, props.optString("caption", said), empty)
        }
    }
}

// One value over time, as a soft filled line with its first and last time
// under it, low and high at the side.
@SuppressLint("ViewConstructor")
class OverTime(context: Context, private val look: Look, private val strands: IntArray, points: List<Pair<Long, Double>>, private val unit: String) : View(context) {
    private val pts = points.sortedBy { it.first }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(2.5f); strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = context.dp(11f); color = look.soft; typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
    private val path = Path(); private val area = Path()

    override fun onMeasure(w: Int, h: Int) {
        val cap = if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(h)
        setMeasuredDimension(MeasureSpec.getSize(w), min(context.dp(140f).toInt(), cap))
    }

    private fun clock(t: Long): String {
        val today = System.currentTimeMillis() - t < 20 * 3600_000L
        return SimpleDateFormat(if (today) "HH:mm" else "d MMM", Locale.getDefault()).format(Date(t))
    }

    override fun onDraw(c: Canvas) {
        if (pts.size < 2) return
        val foot = context.dp(16f)
        val top = context.dp(14f); val h = height - foot - top
        if (h <= 0) return
        val t0 = pts.first().first; val t1 = pts.last().first.let { if (it == t0) t0 + 1 else it }
        val lo = pts.minOf { it.second }; val hi = pts.maxOf { it.second }.let { if (it - lo < 1e-9) lo + 1 else it }
        path.reset(); area.reset()
        pts.forEachIndexed { i, (t, v) ->
            val x = width * (t - t0).toFloat() / (t1 - t0); val y = top + h * (1 - ((v - lo) / (hi - lo)).toFloat())
            if (i == 0) { path.moveTo(x, y); area.moveTo(x, top + h); area.lineTo(x, y) } else { path.lineTo(x, y); area.lineTo(x, y) }
        }
        area.lineTo(width.toFloat(), top + h); area.close()
        line.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, strands, null, Shader.TileMode.CLAMP)
        fill.shader = LinearGradient(0f, top, 0f, top + h, Wash.alpha(strands[0], 0.22f), Wash.alpha(strands[0], 0f), Shader.TileMode.CLAMP)
        c.drawPath(area, fill); c.drawPath(path, line)
        val u = if (unit.isNotEmpty()) " $unit" else ""
        text.textAlign = Paint.Align.LEFT
        c.drawText("high ${Picture.say(pts.maxOf { it.second })}$u · low ${Picture.say(pts.minOf { it.second })}$u", 0f, context.dp(10f), text)
        c.drawText(clock(t0), 0f, height - context.dp(3f), text)
        text.textAlign = Paint.Align.RIGHT
        c.drawText(clock(pts.last().first), width.toFloat(), height - context.dp(3f), text)
    }
}
