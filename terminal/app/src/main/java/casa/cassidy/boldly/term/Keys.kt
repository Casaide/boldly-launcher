package casa.cassidy.boldly.term

import android.content.Context
import android.graphics.Rect
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The keys helper. Hold the keys button and slide onto a key, let go to send
 * it: like the capabilities helper. A quick tap opens or closes the phone's
 * keyboard, as the button's picture says.
 */
class Keys(private val c: Context, private val look: Look, private val send: (String) -> Unit) {
    private val keys = mutableListOf<Pair<TextView, String>>()
    private var hot: TextView? = null
    private var sliding = false
    var bottomInset = 0
        set(v) { field = v; (card.layoutParams as FrameLayout.LayoutParams).bottomMargin = v + c.dp(16f + 36f + 12f).toInt(); card.requestLayout() }

    private val card = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(c.dp(12f).toInt(), c.dp(14f).toInt(), c.dp(12f).toInt(), c.dp(10f).toInt())
        cardLook(look, 26f); elevation = c.dp(16f)
        isClickable = true
    }

    val panel = FrameLayout(c).apply {
        setBackgroundColor(if (look.dark) 0x59050814 else 0x121A2444)
        visibility = View.GONE
        setOnClickListener { hide() }
        addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = c.dp(12f).toInt(); rightMargin = c.dp(12f).toInt(); bottomMargin = c.dp(64f).toInt()
        })
    }

    /** The other way to type (on the screen, or in a box), from the bottom of the helper. */
    var onSwitch: (() -> Unit)? = null
    private val switcher = c.label(look, "", 13f, 600, look.accent).apply {
        setPadding(c.dp(10f).toInt(), c.dp(6f).toInt(), c.dp(4f).toInt(), c.dp(6f).toInt())
        setOnClickListener { hide(); onSwitch?.invoke() }
    }
    var switchText: String
        get() = switcher.text.toString()
        set(v) { switcher.text = v }

    private val setName = c.label(look, "sh", 12f, 400, look.muted)
    private val shellSet = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private val vimSet = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private fun gap() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(6f).toInt() }

    /** vim in front: its keys; anything else: the shell's. */
    fun follow(prog: String?) {
        val vim = prog?.startsWith("vim") == true
        shellSet.visibility = if (vim) View.GONE else View.VISIBLE
        vimSet.visibility = if (vim) View.VISIBLE else View.GONE
        setName.text = if (vim) "vim" else "sh"
    }

    /** A quick tap on the keys button: the phone's keyboard, open or closed. */
    var onTap: (() -> Unit)? = null

    init {
        card.addView(LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(c.caps(look, "KEYS · HOLD AND SLIDE", look.accent), LinearLayout.LayoutParams(0, -2, 1f))
            addView(setName)
            setPadding(c.dp(4f).toInt(), 0, c.dp(4f).toInt(), c.dp(10f).toInt())
        })
        // The set follows the program: the shell's, or vim's (from any mode: Esc first).
        shellSet.addView(rowOf(k("^C", "stop", "\u0003"), k("^D", "end", "\u0004"), k("^R", "search", "\u0012"), k("^L", "clear", "\u000c"), k("^Z", "pause", "\u001a")))
        shellSet.addView(rowOf(k("|", "pass on", "|"), k(">", "into file", ">"), k("~", "home", "~"), k("/", "folder", "/"), k("-", "option", "-"), k("*", "match", "*")), gap())
        val e = "\u001b"
        vimSet.addView(rowOf(k("x", "delete", "${e}x"), k("dd", "line", "${e}dd"), k("u", "undo", "${e}u"), k("^R", "redo", "$e\u0012"), k("/", "search", "$e/")))
        vimSet.addView(rowOf(k("0", "line start", "${e}0"), k("$", "line end", "$e$"), k(":w", "save", "$e:w\r"), k(":wq", "save, quit", "$e:wq\r"), k(":q!", "quit", "$e:q!\r")), gap())
        card.addView(shellSet); card.addView(vimSet.apply { visibility = View.GONE })
        val arrows = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(c).apply { addView(View(c), sq()); addView(k("↑", "", "\u001b[A"), sq()); addView(View(c), sq()) })
            addView(LinearLayout(c).apply { addView(k("←", "", "\u001b[D"), sq()); addView(k("↓", "", "\u001b[B"), sq()); addView(k("→", "", "\u001b[C"), sq()) },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = c.dp(5f).toInt() })
        }
        val nav = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(rowOf(k("Home", "", "\u001b[H"), k("End", "", "\u001b[F")))
            addView(rowOf(k("PgUp", "", "\u001b[5~"), k("PgDn", "", "\u001b[6~")), LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(6f).toInt() })
        }
        card.addView(LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(arrows); addView(nav, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = c.dp(10f).toInt() })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = c.dp(10f).toInt() })
        card.addView(View(c).apply { setBackgroundColor(look.line) }, LinearLayout.LayoutParams(-1, c.dp(1f).toInt()).apply { topMargin = c.dp(10f).toInt(); bottomMargin = c.dp(8f).toInt() })
        card.addView(LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(c.label(look, "Let go on a key to send it", 13f, 400, look.muted).apply { setPadding(c.dp(4f).toInt(), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(switcher)
        })
    }

    private fun sq() = LinearLayout.LayoutParams(c.dp(44f).toInt(), c.dp(44f).toInt()).apply { rightMargin = c.dp(5f).toInt() }

    private fun k(t: String, sub: String, seq: String): View = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        background = round(look.chip, c.dp(14f)); minimumHeight = c.dp(44f).toInt()
        val tv = TextView(c).apply { text = t; textSize = 15f; typeface = Look.mono(c, 500); setTextColor(look.ink); gravity = Gravity.CENTER }
        addView(tv)
        if (sub.isNotEmpty()) addView(c.label(look, sub, 11f, 400, look.muted).apply { gravity = Gravity.CENTER; maxLines = 1; setPadding(c.dp(4f).toInt(), 0, c.dp(4f).toInt(), 0) })
        keys.add(tv to seq)
        tag = tv
        setOnClickListener { pick(tv) }
    }

    private fun rowOf(vararg v: View) = LinearLayout(c).apply {
        v.forEachIndexed { i, x -> addView(x, LinearLayout.LayoutParams(0, c.dp(52f).toInt(), 1f).apply { if (i > 0) leftMargin = c.dp(6f).toInt() }) }
    }
    private fun row(vararg v: View) = card.addView(rowOf(*v), LinearLayout.LayoutParams(-1, -2).apply { if (card.childCount > 1) topMargin = c.dp(6f).toInt() })

    private fun pick(tv: TextView) {
        keys.firstOrNull { it.first == tv }?.let { send(it.second) }
        panel.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        hide()
    }

    fun show() { panel.visibility = View.VISIBLE; panel.alpha = 0f; panel.animate().alpha(1f).setDuration(120).start() }
    fun hide() { highlight(null); panel.visibility = View.GONE; sliding = false }

    private fun highlight(tv: TextView?) {
        if (tv == hot) return
        (hot?.parent as? View)?.background = round(look.chip, c.dp(14f))
        hot = tv
        (tv?.parent as? View)?.let { it.background = round(if (look.dark) dk(0xFF1F6CC4.toInt()) else tint(0xFF1F6CC4.toInt(), .16f), c.dp(14f)); it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    }

    private fun under(x: Float, y: Float): TextView? {
        val r = Rect(); val loc = IntArray(2)
        for ((tv, _) in keys) {
            val box = tv.parent as View
            if (!box.isShown) continue
            box.getLocationOnScreen(loc); r.set(loc[0], loc[1], loc[0] + box.width, loc[1] + box.height)
            if (r.contains(x.toInt(), y.toInt())) return tv
        }
        return null
    }

    /** The keys button for the key row. */
    fun button(): View = ImageView(c).apply {
        setImageResource(R.drawable.g_keys); setColorFilter(look.accent); scaleType = ImageView.ScaleType.CENTER
        cardLook(look, 18f); elevation = c.dp(if (look.dark) 1f else 3f)
        val hold = Runnable { sliding = true; show(); performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { v.postDelayed(hold, 220); true }
                MotionEvent.ACTION_MOVE -> { if (sliding) highlight(under(e.rawX, e.rawY)); true }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(hold)
                    if (sliding) { val h = hot; if (h != null) pick(h) else hide() }
                    else if (panel.visibility == View.VISIBLE) hide() else onTap?.invoke() ?: show()
                    true
                }
                MotionEvent.ACTION_CANCEL -> { v.removeCallbacks(hold); if (sliding) hide(); true }
                else -> false
            }
        }
    }
}
