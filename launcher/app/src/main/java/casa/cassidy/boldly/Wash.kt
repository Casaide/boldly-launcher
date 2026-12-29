package casa.cassidy.boldly

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import kotlin.math.sin
import kotlin.random.Random

// All apps' background: the home background veiled in paper, the strands
// showing more strongly towards the bottom (else, for a theme with no
// picture, a soft wash of the Strands colours and a few faint strands). Drawn once per theme and screen size into one still picture, so it
// costs scrolling nothing. Colours come from theme.json ("strands", else
// the defaults below), so a new theme restyles it too.
object Wash {
    val STRANDS = intArrayOf(Color.parseColor("#3F63D8"), Color.parseColor("#8A5CE0"), Color.parseColor("#F0704A"))

    fun colours(setup: Setup): IntArray = setup.theme.optJSONArray("strands")?.let { a ->
        (0 until a.length()).mapNotNull { runCatching { Color.parseColor(a.getString(it)) }.getOrNull() }.takeIf { it.size >= 2 }?.toIntArray()
    } ?: STRANDS

    fun sheet(context: Context, w: Int, h: Int, look: Look, strands: IntArray, art: Bitmap?): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(look.paper)
        // The home background itself, veiled in paper: faint at the top,
        // the strands showing more strongly towards the bottom.
        if (art != null) {
            val scale = maxOf(w / art.width.toFloat(), h / art.height.toFloat())
            val dw = art.width * scale
            val dh = art.height * scale
            c.drawBitmap(art, null, android.graphics.RectF((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, h.toFloat(), if (look.dark) intArrayOf(alpha(look.paper, 0.92f), alpha(look.paper, 0.84f), alpha(look.paper, 0.45f)) else intArrayOf(alpha(look.paper, 0.94f), alpha(look.paper, 0.88f), alpha(look.paper, 0.55f)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), this)
            }
            return b.copy(Bitmap.Config.HARDWARE, false).also { b.recycle() }
        }
        // The wash: one glow per colour along the bottom, fading upwards.
        strands.forEachIndexed { i, col ->
            val cx = w * (0.1f + 0.8f * i / (strands.size - 1).coerceAtLeast(1))
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = RadialGradient(cx, h * 1.02f, h * 0.55f, intArrayOf(alpha(col, 0.20f), alpha(col, 0.07f), alpha(col, 0f)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        }
        // A whisper of colour at the top too, so the sheet isn't flat.
        Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h * 0.25f, alpha(strands[0], 0.05f), alpha(strands[0], 0f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h * 0.25f, this)
        }
        // Faint strands sweeping up from the bottom-left corner.
        val rnd = Random(7)
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(1.1f); strokeCap = Paint.Cap.ROUND }
        val path = Path()
        repeat(46) { k ->
            val t = k / 45f
            val col = mix(strands, t)
            line.color = alpha(col, 0.10f + 0.10f * rnd.nextFloat())
            path.reset()
            val y0 = h * (0.86f + 0.16f * t)
            val bend = h * (0.05f + 0.04f * rnd.nextFloat())
            path.moveTo(-w * 0.05f, y0)
            var x = -w * 0.05f
            while (x < w * 1.05f) {
                val nx = x + w / 24f
                val ny = y0 - (nx / w) * h * 0.16f - bend * sin(nx / w * 3.1f + t * 2f)
                path.lineTo(nx, ny)
                x = nx
            }
            c.drawPath(path, line)
        }
        return b.copy(Bitmap.Config.HARDWARE, false).also { b.recycle() }
    }

    // Panels (folders, the hold menu, the widget picker): paper with the
    // same wash, gentler.
    fun panel(context: Context, look: Look, strands: IntArray, radius: Float) = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        if (look.dark) intArrayOf(look.card, blend(look.card, strands[0], 0.06f), blend(look.card, strands.last(), 0.08f))
        else intArrayOf(look.paper, blend(look.paper, strands[0], 0.05f), blend(look.paper, strands.last(), 0.08f)),
    ).apply { cornerRadius = radius; setStroke(context.dp(1f).toInt(), blend(if (look.dark) look.card else look.paper, look.ink, 0.08f)) }

    fun alpha(c: Int, a: Float) = Color.argb((a * 255).toInt(), Color.red(c), Color.green(c), Color.blue(c))

    fun blend(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
    )

    private fun mix(cs: IntArray, t: Float): Int {
        val x = t * (cs.size - 1)
        val i = x.toInt().coerceAtMost(cs.size - 2)
        return blend(cs[i], cs[i + 1], x - i)
    }
}
