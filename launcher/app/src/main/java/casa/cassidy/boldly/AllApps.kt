package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.Normalizer
import java.util.Calendar

// What goes in All apps' scrolling column: a tinted card with the apps
// opened most from Boldly, the "All apps" heading, and the grid.
// The A–Z rail sits beside it, outside the scroll.
@SuppressLint("ViewConstructor")
class AllApps(context: Context, icons: IconStore, look: Look) : LinearLayout(context) {
    val now = AppGridView(context, icons, 4, true, look)
    // Apps that arrived in the last few days and haven't been opened yet.
    val fresh = AppGridView(context, icons, 4, true, look)
    private val freshCard = LinearLayout(context)
    private val freshLabel = TextView(context)
    val grid = AppGridView(context, icons, 4, true, look)
    private val card = LinearLayout(context)
    private val cardLabel = TextView(context)
    private val cardWhen = TextView(context)
    private val heading = TextView(context)

    init {
        orientation = VERTICAL
        card.orientation = VERTICAL
        val p = context.dp(14f).toInt()
        card.setPadding(context.dp(4f).toInt(), context.dp(12f).toInt(), context.dp(4f).toInt(), 0)
        val row = LinearLayout(context).apply { orientation = HORIZONTAL; setPadding(p, 0, p, 0) }
        cardLabel.apply { text = "MOST USED"; textSize = 12f; letterSpacing = 0.14f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
        cardWhen.apply { textSize = 12f; letterSpacing = 0.04f; textAlignment = View.TEXT_ALIGNMENT_VIEW_END }
        row.addView(cardLabel, LayoutParams(0, -2, 1f))
        row.addView(cardWhen, LayoutParams(-2, -2))
        card.addView(row)
        card.addView(now, LayoutParams(-1, -2))
        freshCard.orientation = VERTICAL
        freshCard.setPadding(context.dp(4f).toInt(), context.dp(12f).toInt(), context.dp(4f).toInt(), 0)
        freshLabel.apply { text = "NEW"; textSize = 12f; letterSpacing = 0.14f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setPadding(p, 0, p, 0) }
        freshCard.addView(freshLabel)
        freshCard.addView(fresh, LayoutParams(-1, -2))
        freshCard.visibility = GONE
        addView(freshCard, LayoutParams(-1, -2).apply { marginEnd = context.dp(18f).toInt(); bottomMargin = context.dp(10f).toInt() })
        addView(card, LayoutParams(-1, -2).apply { marginEnd = context.dp(18f).toInt() })
        heading.apply { textSize = 12f; letterSpacing = 0.14f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setPadding(context.dp(8f).toInt(), context.dp(20f).toInt(), 0, context.dp(2f).toInt()) }
        addView(heading, LayoutParams(-1, -2))
        grid.setPadding(0, 0, context.dp(18f).toInt(), 0)
        addView(grid, LayoutParams(-1, -2))
        paint(look, Wash.STRANDS)
    }

    fun paint(look: Look, strands: IntArray) {
        card.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
            Wash.alpha(strands[0], 0.11f), Wash.alpha(strands[strands.size / 2], 0.08f), Wash.alpha(strands.last(), 0.12f),
        )).apply { cornerRadius = context.dp(26f); setStroke(context.dp(1f).toInt(), if (look.dark) Wash.alpha(look.ink, 0.10f) else 0xE6FFFFFF.toInt()) }
        freshCard.background = GradientDrawable().apply { cornerRadius = context.dp(26f); setColor(Wash.alpha(strands[0], 0.10f)); setStroke(context.dp(1f).toInt(), Wash.alpha(strands[0], 0.35f)) }
        freshLabel.setTextColor(look.accent)
        fresh.look = look
        cardLabel.setTextColor(look.accent)
        cardWhen.setTextColor(look.soft)
        heading.setTextColor(look.soft)
        now.look = look
        grid.look = look
    }

    fun show(apps: List<App>, forNow: List<App>, newest: List<App> = emptyList()) {
        fresh.apps = newest
        freshCard.visibility = if (newest.isEmpty()) GONE else VISIBLE
        grid.apps = apps
        heading.text = "ALL APPS · ${apps.size}"
        now.apps = forNow
        card.visibility = if (forNow.isEmpty()) GONE else VISIBLE
    }

    // The middle of the row holding the first app with this letter, in
    // scroll pixels, and that letter's apps lit up briefly.
    fun centreOf(letter: Char): Int? {
        val hits = grid.apps.indices.filter { Letters.of(grid.apps[it].label) == letter }
        if (hits.isEmpty()) return null
        grid.light(hits.toSet())
        return grid.top + grid.paddingTop + (hits[0] / 4) * grid.cellHeight + grid.cellHeight / 2
    }
}

object Letters {
    fun of(label: String): Char {
        val c = Normalizer.normalize(label.trim().take(1), Normalizer.Form.NFD).firstOrNull()?.uppercaseChar() ?: '#'
        return if (c in 'A'..'Z') c else if (c.isLetter()) c else '#'
    }
}

// The A–Z rail: the letters apps start with. Touch or slide along it to
// jump; each new letter ticks.
@SuppressLint("ViewConstructor")
class LetterRail(context: Context, private val jump: (Char) -> Unit, private val up: () -> Unit) : View(context) {
    private var letters: List<Char> = emptyList()
    private var current = -1
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.sp(12f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val step = context.dp(21f)

    fun show(apps: List<App>, look: Look) {
        letters = apps.map { Letters.of(it.label) }.distinct()
        paint.color = look.accent
        dot.color = Wash.alpha(look.accent, 0.14f)
        requestLayout(); invalidate()
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dp(28f).toInt(), (letters.size * step).toInt().coerceAtMost(MeasureSpec.getSize(h)))

    private fun gap() = if (letters.isEmpty()) step else minOf(step, height / letters.size.toFloat())

    override fun onDraw(canvas: Canvas) {
        val g = gap()
        letters.forEachIndexed { i, c ->
            val y = g * i + g / 2
            if (i == current) canvas.drawCircle(width / 2f, y, g * 0.55f, dot)
            canvas.drawText(c.toString(), width / 2f, y - (paint.descent() + paint.ascent()) / 2, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent.requestDisallowInterceptTouchEvent(true)
                val i = (e.y / gap()).toInt().coerceIn(0, letters.size - 1)
                if (letters.isNotEmpty() && i != current) {
                    current = i
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    jump(letters[i])
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { current = -1; invalidate(); up() }
        }
        return true
    }
}

// How often each app is opened from Boldly, for "Most used". Counts stay on
// the phone. The pick is redone at most once a day, so the row doesn't
// shuffle each time All apps opens; it changes only when an app falls out
// of the list (uninstalled) or the day turns.
class Usage(context: Context) {
    private val prefs = context.getSharedPreferences("boldly-usage", Context.MODE_PRIVATE)
    private val week = 7 * 24 * 3600_000.0

    // Every open from Boldly counts the same (All apps, home, dock, folders,
    // hold-menu tiles, capabilities). Each open is worth 1, halving every
    // week, so a change of habit shows within days.
    fun opened(app: App) {
        val now = System.currentTimeMillis()
        prefs.edit().putFloat("s|${app.key}", score(app.key, now) + 1f).putLong("t|${app.key}", now).apply()
    }

    private fun score(key: String, now: Long): Float {
        // Counts from before scores: kept, but small, so old habits fade.
        val s = if (prefs.contains("s|$key")) prefs.getFloat("s|$key", 0f) else minOf(prefs.getInt("n|$key", 0), 3).toFloat()
        val t = prefs.getLong("t|$key", now)
        return (s * Math.pow(0.5, (now - t) / week)).toFloat()
    }

    // New: first seen in the last 3 days and not opened since. Apps already
    // here when this started counting are not new.
    fun newest(apps: List<App>, n: Int): List<App> {
        val now = System.currentTimeMillis()
        val first = !prefs.getBoolean("seen-init", false)
        val e = prefs.edit()
        apps.forEach { a -> if (!prefs.contains("f|${a.key}")) e.putLong("f|${a.key}", if (first) 0L else now) }
        if (first) e.putBoolean("seen-init", true)
        e.apply()
        return apps.filter { a ->
            val f = prefs.getLong("f|${a.key}", 0L)
            f > 0 && now - f < 3 * 24 * 3600_000L && prefs.getLong("t|${a.key}", 0L) < f
        }.sortedByDescending { prefs.getLong("f|${it.key}", 0L) }.take(n)
    }

    fun hide(app: App) = prefs.edit().putBoolean("hide|${app.key}", true).apply()

    // Picked afresh each time All apps is filled (while it's out of sight),
    // so it never moves under the finger.
    fun top(apps: List<App>, n: Int): List<App> {
        val now = System.currentTimeMillis()
        return apps.filter { !prefs.getBoolean("hide|${it.key}", false) }.map { it to score(it.key, now) }.filter { it.second >= 0.5f }
            .sortedWith(compareByDescending<Pair<App, Float>> { it.second }.thenBy { it.first.label }).take(n).map { it.first }
    }
}
