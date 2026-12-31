package casa.cassidy.boldly

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import android.view.animation.LinearInterpolator

// The way into the Playground: its name, what it is for, and a small live
// picture of three blocks joined by a moving strand (a read, a check, an
// act), so it explains itself before it's opened.
class PlayCard(c: Context, private val look: Look) : View(c) {
    private val d = c.resources.displayMetrics.density
    private fun dp(v: Float) = v * d
    private val read = 0xFF2F5FD0.toInt()
    private val act = 0xFFC24A1C.toInt()
    private val flow = 0xFF6A7590.toInt()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val words = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val path = Path()
    private var t = 0f
    private val clock = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
    }

    init { isClickable = true; contentDescription = "Playground. Join what Boldly can do and watch it work" }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); clock.start() }
    override fun onDetachedFromWindow() { clock.cancel(); super.onDetachedFromWindow() }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), dp(116f).toInt())

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        // The card: tinted with the accent, a touch stronger when pressed.
        fill.shader = null
        fill.color = Wash.alpha(look.accent, if (isPressed) 0.2f else if (look.dark) 0.16f else 0.09f)
        box.set(0f, 0f, w, h); c.drawRoundRect(box, dp(22f), dp(22f), fill)
        line.pathEffect = null; line.strokeWidth = dp(1.5f); line.color = Wash.alpha(look.accent, 0.35f)
        box.inset(dp(0.75f), dp(0.75f)); c.drawRoundRect(box, dp(21f), dp(21f), line)

        // The picture, on the right: three blocks stepping down.
        val pw = dp(150f); val x0 = w - pw - dp(10f)
        val blocks = listOf(Triple(x0 + dp(4f), dp(14f), read), Triple(x0 + dp(40f), dp(46f), flow), Triple(x0 + dp(76f), dp(78f), act))
        val bw = dp(70f); val bh = dp(24f)
        // The strand joining them, moving, and a bright spot running along it.
        path.reset()
        blocks.zipWithNext().forEach { (a, b) ->
            val ax = a.first + dp(14f); val ay = a.second + bh; val bx = b.first + dp(14f); val by = b.second
            path.moveTo(ax, ay); path.cubicTo(ax, ay + dp(8f), bx, by - dp(8f), bx, by)
        }
        line.color = Wash.alpha(look.ink, 0.35f); line.strokeWidth = dp(2f)
        line.pathEffect = DashPathEffect(floatArrayOf(dp(3f), dp(5f)), -t * dp(16f))
        c.drawPath(path, line)
        line.pathEffect = null
        blocks.forEachIndexed { i, (bx, by, ink) ->
            box.set(bx, by, bx + bw, by + bh)
            fill.color = if (look.dark) Wash.blend(look.card, ink, 0.22f) else Wash.blend(0xFFFFFFFF.toInt(), ink, 0.08f)
            c.drawRoundRect(box, dp(12f), dp(12f), fill)
            // The block that is "live" now glows, one after another.
            val lit = ((t * 3).toInt() % 3) == i
            line.strokeWidth = dp(if (lit) 2f else 1.2f); line.color = Wash.alpha(ink, if (lit) 0.9f else 0.4f)
            c.drawRoundRect(box, dp(12f), dp(12f), line)
            fill.color = ink; c.drawCircle(bx + dp(13f), by + bh / 2, dp(4f), fill)
            words.color = look.ink; words.textSize = dp(10.5f); words.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            c.drawText(listOf("Battery", "If low", "Tell me")[i], bx + dp(23f), by + bh / 2 + dp(3.8f), words)
        }

        // The words, on the left.
        val tx = dp(18f); val room = x0 - tx - dp(6f)
        words.color = look.ink; words.textSize = dp(19f); words.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        c.drawText("Playground", tx, dp(44f), words)
        words.color = look.soft; words.textSize = dp(13f); words.typeface = Typeface.DEFAULT
        var y = dp(66f)
        wrap("Join what Boldly can do and watch it work, live", room).take(3).forEach { c.drawText(it, tx, y, words); y += dp(17f) }
    }

    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }

    private fun wrap(s: String, room: Float): List<String> {
        val out = ArrayList<String>(); var cur = ""
        s.split(' ').forEach { w -> val next = if (cur.isEmpty()) w else "$cur $w"; if (words.measureText(next) <= room || cur.isEmpty()) cur = next else { out += cur; cur = w } }
        if (cur.isNotEmpty()) out += cur
        return out
    }
}
