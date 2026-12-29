package casa.cassidy.boldly.term

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Choreographer
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.OverScroller
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The real terminal grid, drawn by hand: only the rows on screen, fetched
 * from the core once per frame and only when something changed. Scrolling
 * runs on our own scroller through the scrollback, so it stays as smooth as
 * Boldly's All apps. New output keeps the view at the bottom unless you have
 * scrolled up to read.
 */
class TerminalView(c: Context, private val look: Look) : View(c), Choreographer.FrameCallback {
    var session: Session? = null
        set(v) { field = v; lastGen = Long.MIN_VALUE; follow = true; if (v != null && width > 0) onSizeChanged(width, height, width, height); invalidate() }
    var onTap: (() -> Unit)? = null
    /** Called after each drawn frame (the cursor may have moved, or the view scrolled). */
    var onDrawn: (() -> Unit)? = null
    /** Something else shows the cursor (the line being typed at the prompt). */
    var hideCursor = false
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Where the cursor's cell is, in this view. */
    fun cursorX() = padX + state[3] * cellW
    fun cursorY() = padY + state[4] * lineH - scroll
    val side get() = padX
    val bottom get() = padY
    val fontPx get() = text.textSize
    /** Called on a frame where the program changed something. */
    var onChange: (() -> Unit)? = null

    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Look.mono(c); textSize = c.dp(13f)
    }
    private val bold = Typeface(c)
    private val fill = Paint()
    val cellW = text.measureText("M")
    val lineH: Float = ceil(text.fontSpacing * 1.18f)
    private val base = (lineH - (text.descent() - text.ascent())) / 2 - text.ascent()
    private val padX = c.dp(16f)
    private val padY = c.dp(12f)

    private val state = IntArray(7)
    private var buf = IntArray(0)
    private var lastGen = Long.MIN_VALUE
    private var scroll = 0f // pixels from the top of all lines
    private var follow = true
    private val scroller = OverScroller(c)
    private var cols = 0
    private var rows = 0

    /**
     * Touch as a mouse, for programs that take one (vim): "tap", "double" and
     * "wheel" (row -1 up, +1 down) at a cell, 1-based. Returns true when it took it.
     */
    var mouse: ((kind: String, col: Int, row: Int) -> Boolean)? = null
    private var wheel = 0f

    private fun cell(e: MotionEvent): Pair<Int, Int> {
        val col = floor((e.x - padX) / cellW).toInt().coerceIn(0, cols - 1) + 1
        val line = floor((e.y - padY + scroll) / lineH).toInt()
        val row = (line - (state[0] - rows)).coerceIn(0, rows - 1) + 1
        return col to row
    }

    private val gestures = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { scroller.forceFinished(true); wheel = 0f; return true }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            mouse?.let { m ->
                if (m("probe", 0, 0)) {
                    wheel += dy
                    val (col, row) = cell(e2)
                    while (wheel >= lineH) { wheel -= lineH; m("down", col, row) }
                    while (wheel <= -lineH) { wheel += lineH; m("up", col, row) }
                    return true
                }
            }
            scrollTo(scroll + dy); return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean { val (c, r) = cell(e); return mouse?.invoke("double", c, r) == true }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            scroller.fling(0, scroll.toInt(), 0, -vy.toInt(), 0, 0, 0, maxScroll().toInt(), 0, dpi(40f))
            postInvalidateOnAnimation(); return true
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean { val (c, r) = cell(e); if (mouse?.invoke("tap", c, r) != true) onTap?.invoke(); return true }
    })

    private fun contentH() = state[0] * lineH + padY * 2
    private fun maxScroll() = max(0f, contentH() - height)
    private fun scrollTo(y: Float) {
        scroll = y.coerceIn(0f, maxScroll())
        follow = scroll >= maxScroll() - lineH / 2
        invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        return gestures.onTouchEvent(e)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scroll = scroller.currY.toFloat().coerceIn(0f, maxScroll())
            follow = scroll >= maxScroll() - lineH / 2
            postInvalidateOnAnimation()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val s = session ?: return
        cols = max(20, floor((w - padX * 2) / cellW).toInt())
        rows = max(5, floor((h - padY * 2) / lineH).toInt())
        Native.resize(s.handle, cols, rows)
        lastGen = Long.MIN_VALUE
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Choreographer.getInstance().postFrameCallback(this) }
    override fun onDetachedFromWindow() { Choreographer.getInstance().removeFrameCallback(this); super.onDetachedFromWindow() }

    /** Once a frame: redraw only if the program changed the screen. */
    override fun doFrame(t: Long) {
        val s = session
        if (s != null) {
            val g = Native.gen(s.handle)
            if (g != lastGen) {
                lastGen = g
                Native.state(s.handle, state)
                if (follow) scroll = maxScroll()
                invalidate()
                onChange?.invoke()
            }
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDraw(cv: Canvas) {
        val s = session ?: return
        Native.state(s.handle, state)
        val lines = state[0]; val c = state[1]
        if (c == 0) return
        val first = max(0, floor((scroll - padY) / lineH).toInt())
        val last = min(lines, ceil((scroll + height - padY) / lineH).toInt() + 1)
        val count = last - first
        if (count <= 0) return
        if (buf.size < count * c * 4) buf = IntArray(count * c * 4)
        val n = Native.rows(s.handle, first, count, buf)
        val extras = HashMap<Int, String>()
        val sb = StringBuilder()
        for (r in 0 until count) {
            val y = padY + (first + r) * lineH - scroll
            var x = 0
            while (x < c) {
                val i = (r * c + x) * 4
                if (i / 4 >= n) break
                var fg = buf[i + 1]; var bg = buf[i + 2]; val at = buf[i + 3]
                val reverse = at and 32 != 0
                // Run of cells with the same look.
                var end = x + 1
                while (end < c && buf[(r * c + end) * 4 + 1] == fg && buf[(r * c + end) * 4 + 2] == bg && buf[(r * c + end) * 4 + 3] == at) end++
                var fgc = colour(fg, look.ink); var bgc = if (bg == 0) 0 else colour(bg, look.paper)
                if (reverse) { val t = fgc; fgc = if (bgc == 0) look.card else bgc; bgc = t }
                val x0 = padX + x * cellW
                if (bgc != 0) { fill.color = bgc; cv.drawRect(x0, y, padX + end * cellW, y + lineH, fill) }
                // Text, cell by cell where a wide or combined cell breaks the grid.
                sb.setLength(0)
                var runX = x0
                for (k in x until end) {
                    val j = (r * c + k) * 4
                    val cp = buf[j]; val w = buf[j + 3] shr 8
                    if (w == 0) continue
                    if (cp < 0 || w > 1) {
                        flush(cv, sb, runX, y, fgc, at); runX = padX + k * cellW
                        val str = if (cp < 0) extras.getOrPut(cp) { Native.extra(-cp - 1) } else String(Character.toChars(cp))
                        flush(cv, StringBuilder(str), runX, y, fgc, at)
                        runX = padX + (k + w) * cellW
                    } else sb.appendCodePoint(if (cp == 0) ' '.code else cp)
                }
                flush(cv, sb, runX, y, fgc, at)
                x = end
            }
        }
        // Cursor: a soft block in the accent colour, on the live screen only.
        if (state[5] == 1 && !hideCursor) {
            val cy = padY + state[4] * lineH - scroll
            val cx = padX + state[3] * cellW
            fill.color = look.accent; fill.alpha = 110
            cv.drawRoundRect(cx, cy + dp(1f), cx + cellW, cy + lineH - dp(1f), dp(2f), dp(2f), fill)
            fill.alpha = 255
        }
        onDrawn?.invoke()
    }

    private fun flush(cv: Canvas, sb: StringBuilder, x: Float, y: Float, color: Int, at: Int) {
        if (sb.isEmpty() || sb.isBlank()) { sb.setLength(0); return }
        val p = if (at and 1 != 0) bold.paint(text) else text
        p.color = color
        if (at and 2 != 0) p.alpha = 150
        p.textSkewX = if (at and 4 != 0) -0.2f else 0f
        p.isUnderlineText = at and 8 != 0 || at and 128 != 0
        p.isStrikeThruText = at and 64 != 0
        cv.drawText(sb, 0, sb.length, x, y + base, p)
        sb.setLength(0)
    }

    private fun colour(v: Int, def: Int): Int = when (v ushr 24) {
        0 -> def
        1 -> look.indexed(v and 0xFF)
        else -> Color.rgb((v shr 16) and 0xFF, (v shr 8) and 0xFF, v and 0xFF)
    }

    fun toBottom() { follow = true; scroll = maxScroll(); invalidate() }

    /** Bold uses Geist Mono 500 so the grid keeps its width. */
    private class Typeface(c: Context) {
        private val face = Look.mono(c, 500)
        private var p: Paint? = null
        fun paint(base: Paint): Paint = (p ?: Paint(base).apply { typeface = face }.also { p = it })
    }
}
