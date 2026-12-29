package casa.cassidy.boldly.term

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Boldly's parts, as views: ring icons, spaced capitals, cards, pills, the segmented track. */

/** A round icon edged in its own colour with a faint tint inside, as on Boldly's home. */
class Ring(c: Context, private val look: Look, private val colour: Int, glyph: Int, private val size: Float, private val badge: String = "") : FrameLayout(c) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    init {
        setWillNotDraw(false)
        val col = if (look.dark) lift(colour) else colour
        addView(ImageView(c).apply { setImageResource(glyph); setColorFilter(col) }, LayoutParams(dpi(size * .5f), dpi(size * .5f), Gravity.CENTER))
        elevation = dp(4f)
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) { o.setOval(0, 0, v.width, v.height) }
        }
        if (badge.isNotEmpty()) addView(TextView(c).apply {
            text = badge; textSize = 12f; setTextColor(0xFFFFFFFF.toInt()); typeface = Look.outfit(c, 600); gravity = Gravity.CENTER
            background = round(look.coral, dp(11f), look.paper, dpi(2f)); minWidth = dpi(22f)
            elevation = dp(5f)
        }, LayoutParams(LayoutParams.WRAP_CONTENT, dpi(22f), Gravity.TOP or Gravity.END).apply { topMargin = -dpi(4f); rightMargin = -dpi(4f) })
        clipChildren = false
    }
    override fun onDraw(cv: Canvas) {
        val r = width / 2f
        fill.color = if (look.dark) dk(colour) else tint(colour, .11f)
        edge.color = if (look.dark) lift(colour) else colour
        edge.strokeWidth = dp(if (look.dark) 1.5f else 2f)
        cv.drawCircle(r, r, r, fill)
        cv.drawCircle(r, r, r - edge.strokeWidth / 2, edge)
    }
}

fun Context.label(look: Look, s: String, size: Float, weight: Int, color: Int = look.ink) = TextView(this).apply {
    text = s; textSize = size; typeface = Look.outfit(context, weight); setTextColor(color); includeFontPadding = false
}

/** Small spaced capitals, Boldly's section label. */
fun Context.caps(look: Look, s: String, color: Int = look.muted, size: Float = 11f) = label(look, s, size, 600, color).apply { letterSpacing = .14f }

/** A white card with Boldly's soft shadow. */
fun View.cardLook(look: Look, radius: Float) {
    background = round(look.card, dp(radius))
    elevation = dp(if (look.dark) 2f else 6f)
    outlineAmbientShadowColor = look.shadow or 0xFF000000.toInt()
    outlineSpotShadowColor = if (look.dark) 0xFF000000.toInt() else 0xFF141E50.toInt()
}

/** White pill with a coloured dot: Boldly's one button. */
fun Context.pill(look: Look, s: String, dot: Int? = null, bold: Boolean = false) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
    setPadding(dpi(20f), 0, dpi(20f), 0); cardLook(look, 24f)
    if (dot != null) addView(View(context).apply { background = round(dot, dp(5f)) }, LinearLayout.LayoutParams(dpi(9f), dpi(9f)).apply { rightMargin = dpi(10f) })
    addView(label(look, s, 16f, if (bold) 600 else 500).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
    isClickable = true; isFocusable = true
}

/** The tint track with a white selected pill, as in the hold menu's Look control. */
fun Context.track(look: Look, items: List<String>, on: Int, dots: Map<Int, Int> = emptyMap(), click: (Int) -> Unit = {}) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    background = round(look.chip, dp(20f)); setPadding(dpi(4f), dpi(4f), dpi(4f), dpi(4f))
    items.forEachIndexed { i, s ->
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER; setPadding(dpi(14f), 0, dpi(14f), 0)
            dots[i]?.let { addView(View(context).apply { background = round(it, dp(4f)) }, LinearLayout.LayoutParams(dpi(7f), dpi(7f)).apply { rightMargin = dpi(7f) }) }
            addView(label(look, s, 13f, if (i == on) 600 else 500, if (i == on) look.ink else look.muted))
            if (i == on) cardLook(look, 16f).also { elevation = dp(1.5f) }
            setOnClickListener { click(i) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dpi(32f)))
    }
}

/** Boldly's paper veil over the strands: strong at the top, light at the bottom. */
class Veil(c: Context, private val look: Look, private val stops: FloatArray) : View(c) {
    private val p = Paint()
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val base = look.paper and 0xFFFFFF
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(base or ((stops[0] * 255).toInt() shl 24), base or ((stops[1] * 255).toInt() shl 24), base or ((stops[2] * 255).toInt() shl 24)),
            floatArrayOf(0f, .45f, 1f), Shader.TileMode.CLAMP)
    }
    override fun onDraw(cv: Canvas) { cv.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p) }
}

fun Context.strands(look: Look) = ImageView(this).apply {
    scaleType = ImageView.ScaleType.CENTER_CROP
    setImageBitmap(assets.open(if (look.dark) "strands/flight-night.jpg" else "strands/flight.jpg").use { android.graphics.BitmapFactory.decodeStream(it) })
}
