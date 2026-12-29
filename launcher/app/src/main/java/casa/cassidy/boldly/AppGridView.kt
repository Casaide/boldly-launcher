package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import kotlin.math.ceil

// A grid of app icons drawn by hand: one view, one display list. In All apps
// it sits inside a ScrollView and draws every row, so scrolling only moves
// the recorded list on the render thread and the main thread does nothing
// per frame. Labels are measured and cut once, when the apps change.
@SuppressLint("ViewConstructor")
class AppGridView(
    context: Context,
    private val icons: IconStore,
    private val columns: Int,
    private val labels: Boolean,
    look: Look,
) : View(context) {
    var apps: List<App> = emptyList()
        set(v) {
            field = v
            cut = arrayOfNulls(v.size)
            requestLayout()
            invalidate()
        }

    var onTap: (App, Rect) -> Unit = { _, _ -> }
    var onHold: (App, Rect) -> Unit = { _, _ -> }

    var look = look
        set(v) { field = v; text.color = v.ink; invalidate() }

    private val iconSize = icons.size
    private val gap = context.dp(8f).toInt()
    private val padTop = context.dp(10f).toInt()
    private val padBottom = context.dp(12f).toInt()
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.sp(12.5f)
        color = look.ink
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val ascent = text.fontMetrics.ascent
    private val lineHeight = ceil(text.fontMetrics.let { it.descent - it.ascent }).toInt()
    val cellHeight = padTop + iconSize + (if (labels) gap + lineHeight else 0) + padBottom
    private val iconPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pressedPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 140 }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = iconSize / 30f
        color = 0x221A2444
    }
    private var cut = arrayOfNulls<String>(0)

    private var pressed = -1
    private var current = -1
    var onLift: (App, Rect, Float, Float) -> Boolean = { _, _, _, _ -> false }
    var onMove: (Float, Float) -> Unit = { _, _ -> }
    var onDrop: (Float, Float) -> Unit = { _, _ -> }
    var onCancel: () -> Unit = {}
    private val press = HoldDrag(this,
        tap = { if (current >= 0) onTap(apps[current], screenRect(current)) },
        hold = { if (current >= 0) onHold(apps[current], screenRect(current)) },
        lift = { x, y -> current >= 0 && onLift(apps[current], screenRect(current), x, y) },
        move = { x, y -> onMove(x, y) },
        drop = { x, y -> onDrop(x, y) },
        cancel = { onCancel() },
        pressed = { on -> pressed = if (on) current else -1; invalidate() })

    init {
        icons.listen { if (apps.isNotEmpty()) invalidate() }
    }

    val rows get() = (apps.size + columns - 1) / columns

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), paddingTop + paddingBottom + rows * cellHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w != ow) cut = arrayOfNulls(apps.size)
    }

    private fun cellWidth() = (width - paddingLeft - paddingRight) / columns.toFloat()

    private fun iconRect(i: Int, out: Rect = Rect()): Rect {
        val cw = cellWidth()
        val x = (paddingLeft + (i % columns) * cw + (cw - iconSize) / 2).toInt()
        val y = paddingTop + (i / columns) * cellHeight + padTop
        out.set(x, y, x + iconSize, y + iconSize)
        return out
    }

    private fun screenRect(i: Int): Rect {
        val r = iconRect(i)
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        r.offset(loc[0], loc[1])
        return r
    }

    private val r = Rect()
    // The A–Z rail's highlight: that letter's apps sit on a tinted backing,
    // lifted a little, while every other app dims. It stays fully on while a
    // finger is on the rail, holds 2.5 s after letting go, then fades slowly.
    // A scroll or tap ends it early. Only this view redraws; scrolling stays
    // on the render thread.
    private var lit: Set<Int> = emptySet()
    private var level = 0f
    private val backing = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = android.graphics.RectF()
    private val dim = Paint(Paint.FILTER_BITMAP_FLAG)
    private var fade: android.animation.ValueAnimator? = null
    private val letGo = Runnable { to(0f, 900) { lit = emptySet() } }

    fun light(which: Set<Int>) {
        lit = which
        removeCallbacks(letGo)
        to(1f, 140)
    }

    // The finger left the rail: hold, then fade.
    fun release() {
        removeCallbacks(letGo)
        if (lit.isNotEmpty()) postDelayed(letGo, 2500)
    }

    // A scroll or a tap: fade now, quickly.
    fun unlight() {
        if (lit.isEmpty()) return
        removeCallbacks(letGo)
        to(0f, 260) { lit = emptySet() }
    }

    private fun to(target: Float, ms: Long, done: () -> Unit = {}) {
        fade?.cancel()
        fade = android.animation.ValueAnimator.ofFloat(level, target).apply {
            duration = ms
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { level = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(a: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(a: android.animation.Animator) { if (!cancelled) { done(); invalidate() } }
            })
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val cw = cellWidth()
        val on = lit.isNotEmpty() && level > 0f
        if (on) {
            backing.color = Wash.alpha(look.accent, (if (look.dark) 0.34f else 0.22f) * level)
            dim.alpha = (255 * (1f - (if (look.dark) 0.7f else 0.62f) * level)).toInt()
        }
        val ink = text.color
        for (i in apps.indices) {
            val app = apps[i]
            iconRect(i, r)
            val hot = on && i in lit
            val cold = on && !hot
            if (hot) {
                val left = paddingLeft + (i % columns) * cw
                box.set(left + gap / 2f, r.top - gap.toFloat(), left + cw - gap / 2f, r.bottom + gap * 1.6f - ascent + text.descent())
                canvas.drawRoundRect(box, gap * 2f, gap * 2f, backing)
                canvas.save()
                val s = 1f + 0.08f * level
                canvas.scale(s, s, r.exactCenterX(), r.exactCenterY())
                canvas.translate(0f, -gap * 0.25f * level)
            }
            val bmp = icons[app]
            val paint = if (i == pressed) pressedPaint else if (cold) dim else iconPaint
            if (bmp != null) canvas.drawBitmap(bmp, r.left.toFloat(), r.top.toFloat(), paint)
            else canvas.drawCircle(r.exactCenterX(), r.exactCenterY(), iconSize / 2f - emptyPaint.strokeWidth, emptyPaint)
            if (hot) canvas.restore()
            if (!labels) continue
            val label = cut[i] ?: TextUtils.ellipsize(app.label, text, cw - gap, TextUtils.TruncateAt.END).toString().also { cut[i] = it }
            if (cold) text.color = Wash.alpha(ink, dim.alpha / 255f)
            canvas.drawText(label, r.exactCenterX(), r.bottom + gap - ascent, text)
            if (cold) text.color = ink
        }
    }

    private fun hit(x: Float, y: Float): Int {
        val cw = cellWidth()
        val col = ((x - paddingLeft) / cw).toInt()
        val row = ((y - paddingTop) / cellHeight).toInt()
        if (x < paddingLeft || y < paddingTop || col !in 0 until columns) return -1
        val i = row * columns + col
        return if (i in apps.indices) i else -1
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            current = hit(e.x, e.y)
            unlight()
            if (current < 0) return false
            press.down(e)
            return true
        }
        return press.touch(e)
    }
}
