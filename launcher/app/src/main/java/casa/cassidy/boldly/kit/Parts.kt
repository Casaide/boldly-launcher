package casa.cassidy.boldly.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import casa.cassidy.boldly.Look
import casa.cassidy.boldly.Wash
import casa.cassidy.boldly.dp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// The live parts of a full-screen view: drawn by hand, updated in place many
// times a second without rebuilding anything. Each takes its values through
// set(...) from the host; motion runs only while the view is attached and the
// person hasn't asked for less motion.
abstract class LivePart(context: Context, protected val look: Look, protected val strands: IntArray) : View(context) {
    var calm = false
    protected val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.ink }
    protected val soft = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Wash.alpha(look.ink, 0.10f); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    protected val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.accent; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    protected fun text(size: Float, light: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.dp(size); color = look.ink; textAlign = Paint.Align.CENTER
        typeface = Typeface.create(if (light) "sans-serif-light" else "sans-serif-medium", Typeface.NORMAL)
    }
    protected fun hot() = strands.last()
    abstract fun set(p: JSONObject, value: (Any?) -> Any?)
    protected fun num(v: Any?) = (v as? Number)?.toFloat() ?: v?.toString()?.toFloatOrNull()
}

// An arc from min to max with a needle, a mark (Earth's normal field, say),
// the number big in the middle and its unit under it. Options:
//   "scale": "sqrt"   spreads out the low end (0 to 50 lux readable on 0..200)
//   "range": {"low": {"path": "/state/dark"}, "high": {"path": "/state/bright"},
//             "labels": ["On below", "Off above"], "drag": true}
//             two marked, labelled levels with the zone between shaded; with
//             "drag" each can be moved along the arc, which sets its state key.
@SuppressLint("ViewConstructor")
class Dial(context: Context, look: Look, strands: IntArray) : LivePart(context, look, strands) {
    private var v = 0f; private var shown = 0f; private var lo = 0f; private var hi = 100f; private var mark: Float? = null
    private var unit = ""; private var big = ""; private var wrap = false; private var sqrt = false
    private var low: Float? = null; private var high: Float? = null; private var lowKey = ""; private var highKey = ""
    private var labels = listOf("", ""); private var drag = false
    // Told when a level is dragged: its state key and new value.
    var onLevel: ((String, Float) -> Unit)? = null
    private val r = RectF()
    private val num = text(46f, light = true); private val sub = text(13f).apply { color = look.soft }
    private val tag = text(12f).apply { color = look.ink }
    override fun set(p: JSONObject, value: (Any?) -> Any?) {
        num(value(p.opt("value")))?.let { v = it }
        lo = num(value(p.opt("min"))) ?: 0f; hi = num(value(p.opt("max"))) ?: 100f
        mark = num(value(p.opt("mark"))); unit = value(p.opt("unit"))?.toString() ?: ""
        wrap = p.optBoolean("compass"); sqrt = p.optString("scale") == "sqrt"
        p.optJSONObject("range")?.let { rg ->
            if (dragging == null) { low = num(value(rg.opt("low"))); high = num(value(rg.opt("high"))) }
            lowKey = key(rg.opt("low")); highKey = key(rg.opt("high"))
            labels = rg.optJSONArray("labels")?.let { l -> listOf(l.optString(0), l.optString(1)) } ?: listOf("", "")
            drag = rg.optBoolean("drag")
        }
        big = value(p.opt("text"))?.toString() ?: if (v % 1 == 0f) v.toInt().toString() else "%.1f".format(v)
        invalidate()
    }
    private fun key(o: Any?) = (o as? JSONObject)?.optString("path")?.takeIf { it.startsWith("/state/") }?.removePrefix("/state/").orEmpty()
    private fun at(x: Float): Float { val t = ((x - lo) / (hi - lo)).coerceIn(0f, 1f); return if (sqrt) kotlin.math.sqrt(t) else t }
    private fun from(t: Float): Float = lo + (hi - lo) * (if (sqrt) t * t else t)
    private fun say(x: Float) = if (x >= 10 || x % 1 == 0f) Math.round(x).toString() else "%.1f".format(x)

    override fun onMeasure(w: Int, h: Int) { val s = MeasureSpec.getSize(w); setMeasuredDimension(s, (s * 0.74f).toInt()) }
    private fun geo(): Triple<Float, Float, Float> { val cx = width / 2f; val rad = min(width * 0.38f, height * 0.72f); return Triple(cx, rad + context.dp(22f), rad) }

    override fun onDraw(c: Canvas) {
        val (cx, cy, rad) = geo()
        val stroke = context.dp(14f)
        soft.strokeWidth = stroke; accent.strokeWidth = stroke
        r.set(cx - rad, cy - rad, cx + rad, cy + rad)
        val t = at(v)
        shown += (t - shown) * (if (calm) 1f else 0.25f)
        if (wrap) {
            c.drawCircle(cx, cy, rad, soft)
            val a = Math.toRadians((v - 90).toDouble())
            accent.shader = null; accent.color = hot()
            c.drawLine(cx, cy, cx + (rad * 0.8f * cos(a)).toFloat(), cy + (rad * 0.8f * sin(a)).toFloat(), accent)
            listOf("N" to -90.0, "E" to 0.0, "S" to 90.0, "W" to 180.0).forEach { (n, d) ->
                val q = Math.toRadians(d); c.drawText(n, cx + (rad * 1.0f * cos(q)).toFloat(), cy + (rad * 1.0f * sin(q)).toFloat() + sub.textSize / 3, sub)
            }
        } else {
            c.drawArc(r, 180f, 180f, false, soft)
            // The zone between the two levels, shaded.
            val l = low; val h = high
            if (l != null && h != null) {
                val zone = Paint(soft).apply { color = Wash.alpha(hot(), 0.28f) }
                c.drawArc(r, 180f + 180f * at(l), 180f * (at(h) - at(l)).coerceAtLeast(0.005f), false, zone)
            }
            accent.shader = LinearGradient(cx - rad, 0f, cx + rad, 0f, strands, null, Shader.TileMode.CLAMP)
            c.drawArc(r, 180f, 180f * shown.coerceAtLeast(0.003f), false, accent)
            fun tick(x: Float, label: String?, big: Boolean) {
                val a = Math.toRadians(180.0 + 180.0 * at(x))
                val p = Paint(ink).apply { strokeWidth = context.dp(if (big) 4f else 3f); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
                c.drawLine(cx + ((rad - stroke) * cos(a)).toFloat(), cy + ((rad - stroke) * sin(a)).toFloat(), cx + ((rad + stroke) * cos(a)).toFloat(), cy + ((rad + stroke) * sin(a)).toFloat(), p)
                if (big) c.drawCircle(cx + ((rad + stroke * 1.1f) * cos(a)).toFloat(), cy + ((rad + stroke * 1.1f) * sin(a)).toFloat(), context.dp(7f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.ink })
                if (label != null) {
                    val lr = rad + stroke + context.dp(18f)
                    val tx = cx + (lr * cos(a)).toFloat(); val ty = cy + (lr * sin(a)).toFloat()
                    tag.textAlign = if (cos(a) < -0.3) Paint.Align.RIGHT else if (cos(a) > 0.3) Paint.Align.LEFT else Paint.Align.CENTER
                    c.drawText(label, tx, ty, tag)
                }
            }
            mark?.takeIf { low == null || it != low }?.let { tick(it, null, false) }
            if (l != null) tick(l, "${labels[0]} ${say(l)}".trim(), drag)
            if (h != null) tick(h, "${labels[1]} ${say(h)}".trim(), drag)
            // The dial's own ends.
            sub.textAlign = Paint.Align.CENTER
            c.drawText(say(lo), cx - rad, cy + stroke + sub.textSize, sub)
            c.drawText(say(hi), cx + rad, cy + stroke + sub.textSize, sub)
        }
        c.drawText(big, cx, cy - (if (wrap) 0f else rad * 0.12f), num)
        c.drawText(unit, cx, cy - (if (wrap) -sub.textSize * 1.4f else rad * 0.12f - sub.textSize * 1.6f), sub)
        if (!calm && kotlin.math.abs(t - shown) > 0.002f) postInvalidateOnAnimation()
    }

    // Dragging a level: the nearer of the two to the finger follows it.
    private var dragging: Int? = null
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        if (!drag || wrap || low == null || high == null) return super.onTouchEvent(e)
        val (cx, cy, _) = geo()
        val ang = Math.toDegrees(kotlin.math.atan2((e.y - cy).toDouble(), (e.x - cx).toDouble())).let { if (it < 0) it + 360 else it }
        val tt = (((if (ang < 90) 360.0 else ang) - 180.0) / 180.0).toFloat().coerceIn(0f, 1f)
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                val dl = kotlin.math.abs(tt - at(low!!)); val dh = kotlin.math.abs(tt - at(high!!))
                if (minOf(dl, dh) > 0.12f) return false
                dragging = if (dl <= dh) 0 else 1
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val x = from(tt).let { if (it >= 10) Math.round(it).toFloat() else Math.round(it * 2) / 2f }
                if (dragging == 0) low = x.coerceAtMost(high!! - 1f) else if (dragging == 1) high = x.coerceAtLeast(low!! + 1f)
                invalidate()
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                when (dragging) { 0 -> if (lowKey.isNotEmpty()) onLevel?.invoke(lowKey, low!!); 1 -> if (highKey.isNotEmpty()) onLevel?.invoke(highKey, high!!) }
                dragging = null
                performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        return true
    }
}

// The last few seconds of one value, as a soft filled line.
@SuppressLint("ViewConstructor")
class Chart(context: Context, look: Look, strands: IntArray) : LivePart(context, look, strands) {
    private val pts = ArrayDeque<Pair<Long, Float>>()
    private var seconds = 10; private var lo: Float? = null; private var hi: Float? = null
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(2.5f); strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path(); private val area = Path()
    override fun set(p: JSONObject, value: (Any?) -> Any?) {
        seconds = p.optInt("seconds", 10).coerceIn(2, 120)
        lo = num(value(p.opt("min"))); hi = num(value(p.opt("max")))
        num(value(p.opt("value")))?.let { pts.addLast(SystemClock.uptimeMillis() to it) }
        val cut = SystemClock.uptimeMillis() - seconds * 1000L
        while (pts.isNotEmpty() && pts.first().first < cut) pts.removeFirst()
        invalidate()
    }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), context.dp(120f).toInt())
    override fun onDraw(c: Canvas) {
        if (pts.size < 2) return
        val now = SystemClock.uptimeMillis(); val span = seconds * 1000f
        val a = lo ?: pts.minOf { it.second }; val b = (hi ?: pts.maxOf { it.second }).let { if (it - a < 1e-3f) a + 1f else it }
        val pad = context.dp(6f); val h = height - 2 * pad
        path.reset(); area.reset()
        pts.forEachIndexed { i, (t, v) ->
            val x = width * (1 - (now - t) / span); val y = pad + h * (1 - ((v - a) / (b - a)).coerceIn(0f, 1f))
            if (i == 0) { path.moveTo(x, y); area.moveTo(x, height.toFloat()); area.lineTo(x, y) } else { path.lineTo(x, y); area.lineTo(x, y) }
        }
        area.lineTo(width.toFloat(), height.toFloat()); area.close()
        line.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, strands, null, Shader.TileMode.CLAMP)
        fill.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), Wash.alpha(strands[0], 0.22f), Wash.alpha(strands[0], 0f), Shader.TileMode.CLAMP)
        c.drawPath(area, fill); c.drawPath(path, line)
    }
}

// Bands as bars, low to high, in the strands' colours.
@SuppressLint("ViewConstructor")
class Bars(context: Context, look: Look, strands: IntArray) : LivePart(context, look, strands) {
    private var bars = FloatArray(0); private var shown = FloatArray(0)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun set(p: JSONObject, value: (Any?) -> Any?) {
        (value(p.opt("values")) as? JSONArray)?.let { a -> bars = FloatArray(a.length()) { a.optDouble(it).toFloat() }; if (shown.size != bars.size) shown = bars.copyOf() }
        invalidate()
    }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), context.dp(160f).toInt())
    override fun onDraw(c: Canvas) {
        if (bars.isEmpty()) return
        val gap = context.dp(2f); val w = (width - gap * (bars.size - 1)) / bars.size
        var moving = false
        for (i in bars.indices) {
            shown[i] += (bars[i] - shown[i]) * if (calm) 1f else 0.35f
            if (kotlin.math.abs(bars[i] - shown[i]) > 0.005f) moving = true
            val x = i * (w + gap); val top = height * (1 - shown[i].coerceIn(0.03f, 1f))
            p.color = Wash.blend(strands[0], strands.last(), i / (bars.size - 1f).coerceAtLeast(1f))
            c.drawRoundRect(x, top, x + w, height.toFloat(), w / 2, w / 2, p)
        }
        if (moving && !calm) postInvalidateOnAnimation()
    }
}

// Things placed around you: by distance (rings) and, for a sky plot, by x/y.
// A line sweeps round every 3 s; the target pulses in the warm strand colour.
@SuppressLint("ViewConstructor")
class Radar(context: Context, look: Look, strands: IntArray) : LivePart(context, look, strands) {
    private var items = JSONArray(); private var target = ""; private var range = 10f; private var sky = false
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = text(11f).apply { color = look.soft }
    override fun set(p: JSONObject, value: (Any?) -> Any?) {
        items = value(p.opt("items")) as? JSONArray ?: JSONArray()
        target = value(p.opt("target"))?.toString() ?: ""
        range = num(value(p.opt("range"))) ?: 10f
        sky = p.optBoolean("sky")
        invalidate()
    }
    override fun onMeasure(w: Int, h: Int) { val s = MeasureSpec.getSize(w); setMeasuredDimension(s, s) }
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = min(cx, cy) - context.dp(8f)
        soft.strokeWidth = context.dp(1.5f)
        for (k in 1..3) c.drawCircle(cx, cy, r * k / 3, soft)
        val now = SystemClock.uptimeMillis()
        if (!calm) {
            val a = (now % 3000) / 3000.0 * 2 * Math.PI - Math.PI / 2
            accent.strokeWidth = context.dp(2f); accent.shader = null; accent.color = Wash.alpha(look.accent, 0.55f)
            c.drawLine(cx, cy, cx + (r * cos(a)).toFloat(), cy + (r * sin(a)).toFloat(), accent)
        }
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            val (x, y) = if (sky) (cx + r * o.optDouble("x").toFloat()) to (cy + r * o.optDouble("y").toFloat()) else {
                // No bearing from one phone: a steady angle per device, distance from its signal.
                val a = (o.optString("address", o.optString("svid")).hashCode() % 360) * Math.PI / 180
                val d = (o.optDouble("metres", 5.0).toFloat() / range).coerceIn(0.08f, 1f) * r
                (cx + d * cos(a).toFloat()) to (cy + d * sin(a).toFloat())
            }
            val isTarget = target.isNotEmpty() && o.optString("address") == target
            val s = context.dp(if (isTarget) 9f else 6f) * (if (isTarget && !calm) 1f + 0.25f * sin(now / 160.0).toFloat() else 1f)
            dot.color = if (isTarget) hot() else if (sky && !o.optBoolean("strong")) Wash.alpha(look.ink, 0.35f) else look.accent
            c.drawCircle(x, y, s, dot)
            if (isTarget || items.length() <= 8) o.optString("name").takeIf { it.isNotEmpty() }?.let { c.drawText(it.take(14), x, y - s - context.dp(4f), label) }
        }
        if (!calm && isAttachedToWindow) postInvalidateOnAnimation()
    }
}

// A cold-to-hot bar with a marker: value 0..1.
@SuppressLint("ViewConstructor")
class Meter(context: Context, look: Look, strands: IntArray) : LivePart(context, look, strands) {
    private var v = 0f; private var shown = 0f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    override fun set(p: JSONObject, value: (Any?) -> Any?) { num(value(p.opt("value")))?.let { v = it.coerceIn(0f, 1f) }; invalidate() }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), context.dp(28f).toInt())
    override fun onDraw(c: Canvas) {
        shown += (v - shown) * if (calm) 1f else 0.2f
        val h = context.dp(12f); val y = (height - h) / 2
        fill.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, strands, null, Shader.TileMode.CLAMP)
        c.drawRoundRect(0f, y, width.toFloat(), y + h, h / 2, h / 2, fill)
        val x = (h / 2 + (width - h) * shown)
        knob.setShadowLayer(context.dp(3f), 0f, context.dp(1f), 0x33000000)
        c.drawCircle(x, height / 2f, context.dp(11f), knob)
        if (!calm && kotlin.math.abs(v - shown) > 0.003f) postInvalidateOnAnimation()
    }
}

// A small line of recent values, for instrument tiles.
@SuppressLint("ViewConstructor")
class Spark(context: Context, look: Look, strands: IntArray) : LivePart(context, look, strands) {
    private val pts = ArrayDeque<Float>()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(2f); color = look.accent; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    override fun set(p: JSONObject, value: (Any?) -> Any?) {
        num(value(p.opt("value")))?.let { pts.addLast(it); while (pts.size > 40) pts.removeFirst() }
        invalidate()
    }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), context.dp(26f).toInt())
    override fun onDraw(c: Canvas) {
        if (pts.size < 2) return
        val a = pts.min(); val b = pts.max().let { if (it - a < 1e-3f) a + 1 else it }
        path.reset()
        pts.forEachIndexed { i, v -> val x = width * i / 39f; val y = height * (1 - (v - a) / (b - a)) * 0.9f + height * 0.05f; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
        c.drawPath(path, line)
    }
}
