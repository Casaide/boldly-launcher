package casa.cassidy.boldly

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.FrameMetrics
import android.view.View
import android.view.Window
import kotlin.math.roundToInt

// The frame-time readout: switch it on from the hold menu, use the phone,
// screenshot it. It reads Android's own per-frame timings (FrameMetrics),
// so it measures what the screen really showed, not what Boldly thinks.
// A frame is missed when it took longer than the screen's frame budget
// (Android's deadline for that frame, about 8.3 ms at 120 Hz).
class FrameMeter(context: Context, private val window: Window) : View(context) {
    private val thread = HandlerThread("boldly-frames").apply { start() }
    private val worker = Handler(thread.looper)
    private val n = 240
    private val total = LongArray(n)
    private val budget = LongArray(n)
    private var head = 0
    private var count = 0L
    private var missed = 0L
    private var worst = 0L
    private var firstFrame = 0L
    var extra: () -> String = { "" }
    var mark = ""

    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = context.sp(11.5f)
        typeface = Typeface.MONOSPACE
    }
    private val panel = Paint().apply { color = 0xD9101626.toInt() }
    private val ok = Paint().apply { color = 0xFF5BD69A.toInt() }
    private val bad = Paint().apply { color = 0xFFFF6B5A.toInt() }
    private val line = Paint().apply { color = 0x88FFFFFF.toInt(); strokeWidth = context.dp(1f) }
    private val refresh = context.display?.refreshRate ?: 60f

    private val listener = Window.OnFrameMetricsAvailableListener { _, m, _ ->
        val t = m.getMetric(FrameMetrics.TOTAL_DURATION)
        val d = if (Build.VERSION.SDK_INT >= 31) m.getMetric(FrameMetrics.DEADLINE) else (1e9 / refresh).toLong()
        if (m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L && firstFrame == 0L) {
            firstFrame = (m.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) + t) / 1_000_000 - Process.getStartUptimeMillis()
        }
        synchronized(this) {
            total[head] = t
            budget[head] = d
            head = (head + 1) % n
            count++
            if (t > d) missed++
            if (t > worst) worst = t
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            invalidate()
            postDelayed(this, 250)
        }
    }

    init {
        // Always listening, so the start time is known when it's switched on.
        window.addOnFrameMetricsAvailableListener(listener, worker)
        visibility = GONE
    }

    fun show(on: Boolean) {
        visibility = if (on) VISIBLE else GONE
        removeCallbacks(tick)
        if (on) { reset(); post(tick) }
    }

    fun reset() = synchronized(this) {
        total.fill(0); budget.fill(0); head = 0; count = 0; missed = 0; worst = 0
    }

    // One summary line for the scroll test.
    fun summary(): String = synchronized(this) {
        val ms = recent()
        "${count} frames, ${missed} missed (${pct(missed, count)}), p95 ${p(ms, 0.95)} ms, worst ${fmt(worst)} ms"
    }

    private fun recent(): DoubleArray {
        val k = minOf(count, n.toLong()).toInt()
        return DoubleArray(k) { total[(head - 1 - it + n) % n] / 1e6 }.sortedArray()
    }

    private fun p(sorted: DoubleArray, q: Double) = if (sorted.isEmpty()) "-" else "%.1f".format(sorted[((sorted.size - 1) * q).roundToInt()])
    private fun fmt(nanos: Long) = "%.1f".format(nanos / 1e6)
    private fun pct(a: Long, b: Long) = if (b == 0L) "0%" else "%.1f%%".format(a * 100.0 / b)

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), context.dp(150f).toInt())

    override fun onDraw(canvas: Canvas) {
        val lines: List<String>
        val bars = IntArray(n)
        val budgetMs: Double
        synchronized(this) {
            val s = recent()
            val b = budget[(head - 1 + n) % n].takeIf { it > 0 } ?: (1e9 / refresh).toLong()
            budgetMs = b / 1e6
            lines = listOf(
                "Boldly frames  ${refresh.roundToInt()} Hz screen, budget ${"%.1f".format(budgetMs)} ms",
                "last ${s.size}: p50 ${p(s, 0.5)}  p95 ${p(s, 0.95)}  p99 ${p(s, 0.99)} ms",
                "since reset: $count frames, $missed missed (${pct(missed, count)}), worst ${fmt(worst)} ms",
                "start to first frame: ${if (firstFrame > 0) "$firstFrame ms" else "-"}   ${extra()}",
                mark,
            )
            for (i in 0 until n) bars[i] = (total[(head + i) % n] / 1e5).toInt()
        }
        val pad = context.dp(10f)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), panel)
        var y = pad - text.ascent()
        lines.filter { it.isNotEmpty() }.forEach { canvas.drawText(it, pad, y, text); y += text.textSize * 1.3f }
        // Bars: one per frame, the last 240, scaled so the budget line sits at 2/3 height.
        val top = y - text.textSize * 0.4f
        val h = height - top - pad / 2
        val bw = (width - 2 * pad) / n
        val scale = h * 0.66f / (budgetMs * 10)
        for (i in 0 until n) {
            val v = bars[i]
            if (v == 0) continue
            val bh = (v * scale).toFloat().coerceAtMost(h)
            canvas.drawRect(pad + i * bw, height - pad / 2 - bh, pad + (i + 1) * bw - 1, height - pad / 2, if (v / 10.0 > budgetMs) bad else ok)
        }
        val by = (height - pad / 2 - h * 0.66f)
        canvas.drawLine(pad, by, width - pad, by, line)
    }
}
