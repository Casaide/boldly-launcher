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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// Still pictures of an answer, drawn once (no motion, so they cost nothing
// on home): things around you by signal, and a value over time.

// Things heard nearby as dots on rings: the stronger the signal, the nearer
// the middle. One phone can't tell direction, so each dot's angle only keeps
// them apart (spread in name order) and the line under it says so.
@SuppressLint("ViewConstructor")
class Nearby(context: Context, private val look: Look, private val strands: IntArray, private val marks: List<Picture.Mark>, private val unit: String, private val labels: Int = 6) : View(context) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(1.2f); color = Wash.alpha(look.ink, 0.12f) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = context.dp(11f); color = look.soft; textAlign = Paint.Align.CENTER }
    private val me = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.ink }

    // As wide as it's given, and as tall, unless the height is capped (a widget).
    override fun onMeasure(w: Int, h: Int) {
        val width = MeasureSpec.getSize(w)
        val cap = if (MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED) Int.MAX_VALUE else MeasureSpec.getSize(h)
        setMeasuredDimension(width, min(min(width, context.dp(300f).toInt()), cap))
    }

    // Near the middle at the strong end, at the edge at the weak end.
    private fun reach(v: Double?): Float {
        if (v == null) return 1f
        val (lo, hi) = if (unit == "dB") 0.0 to 50.0 else -100.0 to -35.0
        return (1 - ((v - lo) / (hi - lo))).toFloat().coerceIn(0.16f, 1f)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = min(cx, cy) - context.dp(14f)
        if (r <= 0) return
        for (k in 1..3) c.drawCircle(cx, cy, r * k / 3, ring)
        c.drawCircle(cx, cy, context.dp(4f), me)
        val shown = marks.take(40)
        val order = shown.sortedBy { it.label.lowercase() }
        val strongest = shown.filter { it.value != null }.sortedByDescending { it.value }.take(labels).toSet()
        order.forEachIndexed { i, m ->
            val a = i * 137.5 * Math.PI / 180 - Math.PI / 2
            val d = reach(m.value) * r
            val x = cx + d * cos(a).toFloat(); val y = cy + d * sin(a).toFloat()
            dot.color = Wash.blend(strands.last(), strands.first(), reach(m.value))
            c.drawCircle(x, y, context.dp(if (m in strongest) 5.5f else 4f), dot)
            if (m in strongest && m.label.isNotEmpty()) c.drawText(m.label.take(14), x, y - context.dp(8f), label)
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
