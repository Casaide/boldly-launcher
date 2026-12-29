package casa.cassidy.boldly.term

import android.content.Context
import android.content.Intent
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** One thing the sheet offers: a tap runs it, a hold on a command drops it in the box. */
class Cap(val title: String, val sub: String, val colour: Int, val glyph: Int, val cmd: String? = null, val act: (() -> Unit)? = null, val hold: (() -> Unit)? = null)

/**
 * The capabilities sheet: what works here today, in three groups. Opened by
 * the grid button beside send, or by holding send. Lists only things that
 * really work on this phone now.
 */
class Caps(private val c: Context, private val look: Look, private val run: (String) -> Unit, private val drop: (String) -> Unit) {
    var bottomInset = 0
        set(v) { field = v; (card.layoutParams as FrameLayout.LayoutParams).bottomMargin = v + c.dp(16f + 36f + 12f).toInt(); card.requestLayout() }

    private val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
    private val title = c.caps(look, "CAPABILITIES", look.accent)
    private val back = ImageView(c).apply {
        setImageResource(R.drawable.g_back); setColorFilter(look.ink); scaleType = ImageView.ScaleType.CENTER
        visibility = View.GONE
    }
    private var groups: List<Pair<String, List<Cap>>> = emptyList()

    private val card = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(c.dp(10f).toInt(), c.dp(14f).toInt(), c.dp(10f).toInt(), c.dp(8f).toInt())
        cardLook(look, 26f); elevation = c.dp(16f); isClickable = true
        addView(LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(back, LinearLayout.LayoutParams(c.dp(32f).toInt(), c.dp(28f).toInt()))
            addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            setPadding(c.dp(6f).toInt(), 0, c.dp(6f).toInt(), c.dp(6f).toInt())
        })
        addView(ScrollView(c).apply { isVerticalScrollBarEnabled = false; addView(list) },
            LinearLayout.LayoutParams(-1, (c.resources.displayMetrics.heightPixels * .56f).toInt()))
        addView(c.label(look, "Tap to run. Hold a command to change it first.", 13f, 400, look.muted).apply {
            gravity = Gravity.CENTER; setPadding(0, c.dp(8f).toInt(), 0, c.dp(2f).toInt())
        }, LinearLayout.LayoutParams(-1, -2))
    }

    val panel = FrameLayout(c).apply {
        setBackgroundColor(if (look.dark) 0x59050814 else 0x121A2444)
        visibility = View.GONE
        setOnClickListener { hide() }
        addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = c.dp(12f).toInt(); rightMargin = c.dp(12f).toInt(); bottomMargin = c.dp(64f).toInt()
        })
    }

    init { back.setOnClickListener { fill() } }

    fun show(g: List<Pair<String, List<Cap>>>) {
        groups = g; fill()
        panel.visibility = View.VISIBLE; panel.alpha = 0f; panel.animate().alpha(1f).setDuration(120).start()
        panel.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    fun hide() { panel.visibility = View.GONE }
    /** Opens the sheet straight onto a page. */
    fun showPage(name: String, rows: List<View>) {
        if (!open) { panel.visibility = View.VISIBLE; panel.alpha = 0f; panel.animate().alpha(1f).setDuration(120).start() }
        page(name, rows)
    }
    val open get() = panel.visibility == View.VISIBLE

    private fun fill() {
        back.visibility = View.GONE; title.text = "CAPABILITIES"
        list.removeAllViews()
        for ((name, caps) in groups) {
            list.addView(c.caps(look, name).apply { setPadding(c.dp(8f).toInt(), c.dp(12f).toInt(), 0, c.dp(4f).toInt()) })
            caps.forEach { list.addView(row(it)) }
        }
    }

    /** A second page in the same sheet, such as the app list. */
    fun page(name: String, rows: List<View>) {
        back.visibility = View.VISIBLE; title.text = name
        list.removeAllViews(); rows.forEach { list.addView(it) }
    }

    fun rowFor(cap: Cap): View = row(cap).also { (it as LinearLayout).layoutParams = LinearLayout.LayoutParams(-1, -2) }

    private fun row(cap: Cap): View = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(c.dp(8f).toInt(), c.dp(7f).toInt(), c.dp(8f).toInt(), c.dp(7f).toInt())
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(look.chip), null, round(look.chip, c.dp(16f)))
        addView(Ring(c, look, cap.colour, cap.glyph, 40f).apply { elevation = 0f }, LinearLayout.LayoutParams(c.dp(40f).toInt(), c.dp(40f).toInt()))
        addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(c.label(look, cap.title, 16f, 500))
            addView(TextView(c).apply {
                text = cap.sub; textSize = 13f; setTextColor(look.muted); includeFontPadding = false
                typeface = if (cap.cmd != null && cap.sub == cap.cmd) Look.mono(c) else Look.outfit(c, 400)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, c.dp(3f).toInt(), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = c.dp(12f).toInt() })
        setOnClickListener { hide(); cap.act?.invoke() ?: cap.cmd?.let(run) }
        if (cap.hold != null) setOnLongClickListener { cap.hold.invoke(); true }
        else if (cap.cmd != null) setOnLongClickListener { hide(); drop(cap.cmd); true }
    }

    /** A row for an app: its own icon and name. */
    fun appRow(name: String, icon: android.graphics.drawable.Drawable, open: () -> Unit): View = LinearLayout(c).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(c.dp(8f).toInt(), c.dp(6f).toInt(), c.dp(8f).toInt(), c.dp(6f).toInt())
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(look.chip), null, round(look.chip, c.dp(16f)))
        addView(ImageView(c).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(c.dp(40f).toInt(), c.dp(40f).toInt()))
        addView(c.label(look, name, 16f, 500).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
            LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = c.dp(12f).toInt() })
        setOnClickListener { hide(); open() }
    }
}
