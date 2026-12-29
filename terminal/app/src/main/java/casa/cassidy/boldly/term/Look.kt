package casa.cassidy.boldly.term

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View

/**
 * Boldly's look: the Strands light and night colours, Outfit for words,
 * Geist Mono for the terminal, and 16 terminal colours picked to read on
 * paper (light) and on deep blue (dark).
 */
class Look(val dark: Boolean) {
    val paper = if (dark) 0xFF121A33.toInt() else 0xFFF7F5F0.toInt()
    val card = if (dark) 0xFF1F2849.toInt() else Color.WHITE
    val ink = if (dark) 0xFFEEF1FA.toInt() else 0xFF1A2444.toInt()
    val muted = if (dark) 0xFFB4BDD8.toInt() else 0xFF5A6480.toInt()
    val accent = if (dark) 0xFF7DB3FF.toInt() else 0xFF1F6CC4.toInt()
    val chip = if (dark) 0xFF172042.toInt() else 0xFFEEF0F6.toInt()
    val line = if (dark) 0xFF2A3458.toInt() else 0xFFE6E9F1.toInt()
    val coral = 0xFFE8542A.toInt()
    val violet = if (dark) 0xFFB39CFF.toInt() else 0xFF7B5CE6.toInt()
    val shadow = if (dark) 0x59000000 else 0x1A141E50
    val green get() = ansi[2]
    val ansi: IntArray = (if (dark) intArrayOf(
        0x6B76A0, 0xFF7A85, 0x6EDB9E, 0xF2C66D, 0x7DB3FF, 0xD09CFF, 0x6BD9E0, 0xD5DBEA,
        0x8E98BF, 0xFF9AA3, 0x93EBB9, 0xFFD98F, 0xA3CBFF, 0xE2BDFF, 0x9AE9EE, 0xFFFFFF)
    else intArrayOf(
        0x1A2444, 0xC42B3A, 0x1E7F4F, 0x8A6100, 0x1F6CC4, 0x8E3BBF, 0x0E7C86, 0x5A6480,
        0x4A5470, 0xA3152A, 0x146B40, 0x7A5200, 0x1559A8, 0x7A2DA8, 0x0A6970, 0x3A4560)).map { it or 0xFF000000.toInt() }.toIntArray()

    /** Palette entry n (0..255): our 16, then the standard cube and greys. */
    fun indexed(n: Int): Int = when {
        n < 16 -> ansi[n]
        n < 232 -> { val i = n - 16; val s = intArrayOf(0, 95, 135, 175, 215, 255); Color.rgb(s[i / 36], s[i / 6 % 6], s[i % 6]) }
        else -> { val g = 8 + (n - 232) * 10; Color.rgb(g, g, g) }
    }

    companion object {
        fun of(c: Context) = Look((c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES)
        private val faces = HashMap<String, Typeface>()
        fun font(c: Context, name: String): Typeface = faces.getOrPut(name) { Typeface.createFromAsset(c.assets, "fonts/$name.ttf") }
        fun outfit(c: Context, w: Int) = font(c, "outfit_$w")
        fun mono(c: Context, w: Int = 400) = font(c, "geistmono_$w")
    }
}

fun Context.dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)
fun View.dp(v: Float) = context.dp(v)
fun Context.dpi(v: Float) = dp(v).toInt()
fun View.dpi(v: Float) = context.dp(v).toInt()

fun round(color: Int, radius: Float, stroke: Int = 0, strokeW: Int = 0) = GradientDrawable().apply {
    setColor(color); cornerRadius = radius
    if (strokeW > 0) setStroke(strokeW, stroke)
}

fun tint(c: Int, a: Float): Int = Color.rgb(
    (255 - (255 - Color.red(c)) * a).toInt(), (255 - (255 - Color.green(c)) * a).toInt(), (255 - (255 - Color.blue(c)) * a).toInt())

/** Dark-look icon colours: lifted to at least 66% lightness, fill 20% over #1C2547. */
fun lift(c: Int): Int {
    val hsl = FloatArray(3); android.graphics.Color.colorToHSV(c, hsl)
    val r = Color.red(c) / 255f; val g = Color.green(c) / 255f; val b = Color.blue(c) / 255f
    val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val l = (mx + mn) / 2; val d = mx - mn
    val s = if (d == 0f) 0f else d / (1 - kotlin.math.abs(2 * l - 1))
    if (s < .2f) return 0xFFD5DBEA.toInt()
    return hsl2rgb(hsl[0], minOf(s, .9f), maxOf(l, .66f))
}
fun dk(c: Int): Int { val l = lift(c); return Color.rgb((Color.red(l) * .2f + 0x1C * .8f).toInt(), (Color.green(l) * .2f + 0x25 * .8f).toInt(), (Color.blue(l) * .2f + 0x47 * .8f).toInt()) }
private fun hsl2rgb(h: Float, s: Float, l: Float): Int {
    val c = (1 - kotlin.math.abs(2 * l - 1)) * s; val x = c * (1 - kotlin.math.abs((h / 60) % 2 - 1)); val m = l - c / 2
    val (r, g, b) = when { h < 60 -> Triple(c, x, 0f); h < 120 -> Triple(x, c, 0f); h < 180 -> Triple(0f, c, x); h < 240 -> Triple(0f, x, c); h < 300 -> Triple(x, 0f, c); else -> Triple(c, 0f, x) }
    return Color.rgb(((r + m) * 255).toInt(), ((g + m) * 255).toInt(), ((b + m) * 255).toInt())
}
