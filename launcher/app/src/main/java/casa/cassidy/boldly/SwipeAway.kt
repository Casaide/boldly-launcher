package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

// Holds one view that a sideways swipe puts away, either way, the way a
// notification goes. Vertical moves stay with the list that scrolls it.
// Far enough or fast enough and it slides off, then `gone` runs; otherwise
// it settles back.
class SwipeAway(context: Context, private val gone: () -> Unit) : FrameLayout(context) {
    var on = true
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var x0 = 0f
    private var y0 = 0f
    private var dragging = false
    private var tracker: VelocityTracker? = null

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (!on) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; dragging = false }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - x0
                if (!dragging && abs(dx) > slop && abs(dx) > abs(e.y - y0) * 1.5f) {
                    dragging = true
                    x0 = e.x
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(e)
        val v = getChildAt(0) ?: return true
        val t = tracker ?: VelocityTracker.obtain().also { tracker = it }
        t.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                v.translationX = e.x - x0
                v.alpha = 1f - minOf(0.6f, abs(v.translationX) / width)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                t.computeCurrentVelocity(1000)
                val fling = abs(t.xVelocity) > 1000f && t.xVelocity * v.translationX > 0
                dragging = false
                t.recycle(); tracker = null
                if (e.actionMasked == MotionEvent.ACTION_UP && (abs(v.translationX) > width * 0.35f || fling)) {
                    val to = if (v.translationX < 0) -width.toFloat() else width.toFloat()
                    v.animate().translationX(to).alpha(0f).setDuration(160).withEndAction { gone() }.start()
                } else v.animate().translationX(0f).alpha(1f).setDuration(180).start()
            }
        }
        return true
    }
}
