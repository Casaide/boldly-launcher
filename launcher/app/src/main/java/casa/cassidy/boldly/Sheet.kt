package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.abs

// The dimmed layer behind a sheet (folder, widget picker, a widget's full
// view). A tap outside closes it; so does pulling the sheet down, once
// whatever is under the finger is scrolled to its top. The sheet follows
// the finger and springs back if let go early.
@SuppressLint("ViewConstructor")
class SwipeScrim(context: Context, private val close: () -> Unit) : FrameLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var x0 = 0f
    private var y0 = 0f
    private var dragging = false
    private var tracker: VelocityTracker? = null
    private val sheet get() = getChildAt(0)

    init { setOnClickListener { close() } }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; dragging = false; tracker?.clear() }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.y - y0
                if (!dragging && dy > slop && dy > abs(e.x - x0) * 1.2f && !scrollsUp(this, x0, y0)) {
                    dragging = true
                    y0 = e.y
                    return true
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(e)
        val s = sheet ?: return true
        if (tracker == null) tracker = VelocityTracker.obtain()
        tracker!!.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> s.translationY = maxOf(0f, e.y - y0)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracker!!.computeCurrentVelocity(1000)
                val v = tracker!!.yVelocity
                dragging = false
                if (e.actionMasked == MotionEvent.ACTION_UP && (s.translationY > s.height * 0.25f || v > 1200f)) {
                    s.animate().translationY(s.height.toFloat()).setDuration(180).start()
                    close()
                } else s.animate().translationY(0f).setDuration(200).start()
            }
        }
        return true
    }

    // Can anything under this point still scroll up?
    private fun scrollsUp(g: ViewGroup, x: Float, y: Float): Boolean {
        for (i in g.childCount - 1 downTo 0) {
            val c = g.getChildAt(i)
            if (c.visibility != View.VISIBLE) continue
            val cx = x - c.left - c.translationX + g.scrollX
            val cy = y - c.top - c.translationY + g.scrollY
            if (cx < 0 || cy < 0 || cx > c.width || cy > c.height) continue
            if (c.canScrollVertically(-1)) return true
            if (c is ViewGroup && scrollsUp(c, cx, cy)) return true
        }
        return false
    }
}
