package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import kotlin.math.abs

// Home: clock and date at the top, cards under them, the apps from
// home.json just above the dock, and the dock along the bottom. Framework
// views only; the two app rows are HomeGrids.
@SuppressLint("ViewConstructor")
class HomeView(context: Context, private var look: Look, val items: HomeGrid, val dock: HomeGrid) : LinearLayout(context) {
    val clock = TextClock(context).apply {
        textSize = 76f
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        includeFontPadding = false
        letterSpacing = -0.02f
    }
    val date = TextClock(context).apply {
        format12Hour = "EEEE, d MMMM"
        format24Hour = "EEEE, d MMMM"
        textSize = 17f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    // Catch-up's line under the date (CatchupPanel fills it).
    val slot = android.widget.FrameLayout(context)
    val cards = LinearLayout(context).apply { orientation = VERTICAL }
    var onCardGone: (String) -> Unit = {}
    // The swipe-up hint above the dock. Its space stays when it fades, so
    // the dock never moves.
    val hint = Hint(context)

    init {
        orientation = VERTICAL
        val side = context.dp(20f).toInt()
        setPadding(side, 0, side, 0)
        addView(clock, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(36f).toInt(); marginStart = context.dp(4f).toInt() })
        addView(date, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(2f).toInt(); marginStart = context.dp(6f).toInt() })
        addView(slot, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(20f).toInt(); marginStart = context.dp(2f).toInt() })
        addView(cards, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(20f).toInt() })
        addView(View(context), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(items, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(hint, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(22f).toInt()))
        addView(dock, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = context.dp(8f).toInt() })
        paint()
    }

    fun apply(setup: Setup, hidden: Set<String>) {
        look = setup.look
        paint()
        clock.visibility = if (setup.clock) VISIBLE else GONE
        val pattern = if (setup.hours == 12) "h:mm" else "HH:mm"
        clock.format12Hour = pattern
        clock.format24Hour = pattern
        date.visibility = if (setup.date) VISIBLE else GONE
        cards.removeAllViews()
        setup.cards.forEach { (title, text) ->
            val id = "${title.orEmpty()}\n$text".hashCode().toString()
            if (id !in hidden) cards.addView(Card(context, setup.look, title, text) { onCardGone(id) },
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = context.dp(10f).toInt() })
        }
    }

    // Whether a point on home lands on a card (cards swipe sideways to go away).
    fun onCard(x: Float, y: Float): Boolean = cards.childCount > 0 &&
        x >= cards.left && x < cards.right && y >= cards.top + translationY && y < cards.bottom + translationY

        private fun paint() {
        clock.setTextColor(look.ink)
        date.setTextColor(look.soft)
        hint.colour = look.soft
        hint.dots = look.ink to look.paper
    }
}

// A card from home.json. Swipe it sideways to put it away.
@SuppressLint("ViewConstructor")
class Card(context: Context, look: Look, title: String?, text: String, private val gone: () -> Unit) : LinearLayout(context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var tracker: VelocityTracker? = null

    init {
        orientation = VERTICAL
        val pad = context.dp(16f).toInt()
        setPadding(pad, pad - context.dp(2f).toInt(), pad, pad)
        background = GradientDrawable().apply {
            cornerRadius = context.dp(22f)
            setColor(look.glass)
        }
        elevation = context.dp(1f)
        if (title != null) addView(TextView(context).apply {
            this.text = title
            textSize = 15f
            setTextColor(look.accent)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        addView(TextView(context).apply {
            this.text = text
            textSize = 15f
            setTextColor(look.ink)
            setLineSpacing(0f, 1.15f)
            gravity = Gravity.START
        })
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { downX = e.rawX; downY = e.rawY; dragging = false }
        if (e.actionMasked == MotionEvent.ACTION_MOVE && abs(e.rawX - downX) > slop && abs(e.rawX - downX) > abs(e.rawY - downY)) {
            dragging = true
            parent.requestDisallowInterceptTouchEvent(true)
        }
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (tracker == null) tracker = VelocityTracker.obtain()
        tracker!!.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.rawX - downX) > slop) { dragging = true; parent.requestDisallowInterceptTouchEvent(true) }
                if (dragging) {
                    translationX = e.rawX - downX
                    alpha = 1f - (abs(translationX) / width).coerceIn(0f, 1f) * 0.8f
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracker!!.computeCurrentVelocity(1000)
                val v = tracker!!.xVelocity
                tracker!!.recycle(); tracker = null
                val away = e.actionMasked == MotionEvent.ACTION_UP && (abs(translationX) > width / 3 || abs(v) > 1200 && v * translationX > 0)
                if (away) {
                    val dir = if (translationX + v * 0.05f > 0) 1 else -1
                    animate().translationX(dir * width * 1.1f).alpha(0f).setDuration(180).withEndAction {
                        // Cards under it slide up into the space instead of jumping.
                        val p = parent as? LinearLayout
                        animate().setListener(null)
                        val h = height + (layoutParams as LayoutParams).bottomMargin
                        val i = p?.indexOfChild(this) ?: -1
                        if (p != null) for (k in i + 1 until p.childCount) p.getChildAt(k).apply { translationY = h.toFloat(); animate().translationY(0f).setDuration(220).start() }
                        p?.removeView(this)
                        gone()
                    }.start()
                } else animate().translationX(0f).alpha(1f).setDuration(180).start()
                dragging = false
            }
        }
        return true
    }
}

// A faint chevron: swipe up (or tap) for All apps. Beside it, a small dot
// for each page beside home, on its side, so people know there's one to swipe to.
class Hint(context: Context) : View(context) {
    var colour = 0
        set(v) { field = v; paint.color = v; invalidate() }
    // The dots stand out on any background: the ink colour with a halo of the paper colour.
    var dots = 0 to 0
        set(v) { field = v; dot.color = v.first; halo.color = Wash.alpha(v.second, 0.85f); invalidate() }
    var pages = 0 to 0
        set(v) {
            if (v == field) return
            field = v; invalidate()
            val (l, r) = v
            contentDescription = "All apps" + when {
                l > 0 && r > 0 -> ". Pages on both sides"
                l > 0 -> ". " + (if (l == 1) "A page" else "$l pages") + " to the left: swipe right"
                r > 0 -> ". " + (if (r == 1) "A page" else "$r pages") + " to the right: swipe left"
                else -> ""
            }
        }
    private val dot = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val halo = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    // How much of the chevron shows (it fades as people learn the swipe up).
    var fade = 0.8f
        set(v) { field = v; invalidate() }
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = context.dp(2.2f)
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
    }
    private val path = android.graphics.Path()

    init { contentDescription = "All apps" }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val w = context.dp(11f)
        val h = context.dp(4.5f)
        val cx = width / 2f
        val cy = height / 2f
        path.reset()
        path.moveTo(cx - w, cy + h / 2); path.lineTo(cx, cy - h / 2); path.lineTo(cx + w, cy + h / 2)
        paint.alpha = (fade.coerceIn(0f, 1f) * 255).toInt()
        if (fade > 0f) canvas.drawPath(path, paint)
        val r = context.dp(3f)
        val ring = context.dp(1.5f)
        val first = w + context.dp(16f)
        val step = context.dp(13f)
        fun at(x: Float) { canvas.drawCircle(x, cy, r + ring, halo); canvas.drawCircle(x, cy, r, dot) }
        for (k in 0 until pages.first) at(cx - first - k * step)
        for (k in 0 until pages.second) at(cx + first + k * step)
    }
}
