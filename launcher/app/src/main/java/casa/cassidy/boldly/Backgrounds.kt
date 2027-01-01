package casa.cassidy.boldly

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Every background Boldly shows, by its theme name:
//   strands/<name>   one of the pictures that ship with Boldly
//   lines/<shape>-<colours>   lines Boldly draws itself, light or dark with Look
//   anything else    a picture file in the Boldly folder
object Backgrounds {
    fun load(context: Context, name: String, dir: File, dark: Boolean, opts: BitmapFactory.Options? = null): Bitmap? = runCatching {
        when {
            name.startsWith("strands/") -> context.assets.open("$name.jpg").use { BitmapFactory.decodeStream(it, null, opts) }
            name.startsWith("lines/") -> Lines.file(context, name.removePrefix("lines/"), dark)?.let { BitmapFactory.decodeFile(it.path, opts) }
            else -> File(dir, name).takeIf { it.canonicalPath.startsWith(dir.canonicalPath) }?.let { BitmapFactory.decodeFile(it.path, opts) }
        }
    }.getOrNull()

    // The picture, or Boldly's own when it can't be read.
    fun loadOr(context: Context, name: String, dir: File, dark: Boolean, opts: BitmapFactory.Options? = null): Bitmap =
        load(context, name, dir, dark, opts) ?: context.assets.open(if (dark) "strands/flight-night.jpg" else "strands/flight.jpg").use { BitmapFactory.decodeStream(it, null, opts)!! }

    // Only Boldly's own lines flow. A person's own picture stays still,
    // with nothing drawn over it; it only slides between pages.
    fun flows(name: String) = name.startsWith("strands/") || name.startsWith("lines/")

    // Boldly's own pictures live in the app; a person's own is in the folder.
    fun builtIn(name: String) = flows(name)

    // A copy of the person's own picture in app storage, for the seconds
    // after a restart when the folder can't be read yet.
    private fun keptFile(c: Context) = File(c.filesDir, "boldly-good/background")
    private fun keptTag(c: Context) = File(c.filesDir, "boldly-good/background.name")
    fun keep(c: Context, name: String, dir: File) = runCatching {
        if (builtIn(name)) return@runCatching
        val src = File(dir, name).takeIf { it.isFile && it.canonicalPath.startsWith(dir.canonicalPath) } ?: return@runCatching
        val tag = "$name\n${src.length()} ${src.lastModified()}"
        if (runCatching { keptTag(c).readText() }.getOrNull() == tag) return@runCatching
        keptFile(c).parentFile?.mkdirs()
        src.copyTo(keptFile(c), overwrite = true)
        keptTag(c).writeText(tag)
    }
    fun kept(c: Context, name: String, opts: BitmapFactory.Options? = null): Bitmap? = runCatching {
        if (keptTag(c).readText().substringBefore('\n') != name) null else BitmapFactory.decodeFile(keptFile(c).path, opts)
    }.getOrNull()

    // The dark-look partner of a background: Boldly's pictures have night
    // versions; drawn lines and photos stay the same name.
    fun night(name: String) = when (name) { "strands/flight" -> "strands/flight-night"; "strands/calm" -> "strands/calm-night"; else -> name }
}

// Lines drawn in code, wide enough to spread across pages beside home.
// The same name always gives the same picture.
object Lines {
    // Angled ones first: they have the most shape. The flat horizon last.
    val CHOICES = listOf("rise-sky", "wave-sea", "fan-dusk", "rise-ember", "wave-dusk", "fan-sea", "rise-ink", "wave-sky", "horizon-dusk", "horizon-sea")
    private val SHAPES = setOf("rise", "wave", "fan", "horizon")
    private val COLOURS = mapOf(
        "sky" to intArrayOf(0x466EDC, 0x785ADC, 0xAA64D2, 0xEB786E),
        "dusk" to intArrayOf(0xF0AA5A, 0xEB6E78, 0xAA50A0, 0x5A4696),
        "sea" to intArrayOf(0x28AAAA, 0x2878C8, 0x4650BE, 0x7846B4),
        "ember" to intArrayOf(0xF5BE46, 0xF0823C, 0xDC5046, 0xA0325A),
        "ink" to intArrayOf(0x3C4664, 0x5A6482, 0x7882A0, 0x505A78),
    )
    // Drawn in this space, then scaled to the screen.
    private const val W = 1300f
    private const val H = 1688f

    fun valid(name: String) = name.substringBefore('-') in SHAPES && name.substringAfter('-', "") in COLOURS

    // Drawn once per name, look and size, then kept as a file.
    fun file(context: Context, name: String, dark: Boolean, height: Int = screen(context)): File? {
        if (!valid(name)) return null
        // PNG: JPEG halves the colour detail, and thin lines on dark break into dots.
        val f = File(context.filesDir, "lines/$name-${if (dark) "dark" else "light"}-$height.png")
        if (f.exists()) return f
        val bmp = draw(name, dark, height)
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // The JPEG copies older versions kept.
        f.parentFile?.listFiles()?.filter { it.name.endsWith(".jpg") }?.forEach { it.delete() }
        tmp.renameTo(f)
        return f
    }

    private fun screen(context: Context) = context.resources.displayMetrics.let { maxOf(it.heightPixels, it.widthPixels) }.coerceIn(800, 2600)

    fun draw(name: String, dark: Boolean, height: Int): Bitmap {
        val shape = name.substringBefore('-')
        val colours = COLOURS[name.substringAfter('-')] ?: COLOURS.getValue("sky")
        val k = height / H
        val bmp = Bitmap.createBitmap((W * k).toInt(), height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(if (dark) Color.rgb(18, 26, 51) else Color.rgb(247, 245, 240))
        c.scale(k, k)
        val r = java.util.Random(7)
        fun rnd(a: Double, b: Double) = a + r.nextDouble() * (b - a)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val path = Path()
        val n = if (shape == "rise") 3200 else 1100
        for (i in 0 until n) {
            val u = i.toDouble() / n
            var x: Double; var y: Double; val steps: Int; val t: Double
            val angle: (Double, Double) -> Double
            when (shape) {
                "rise" -> {
                    x = rnd(-0.7, 0.8) * W; y = rnd(0.45, 1.2) * H
                    if (y < H * (1.0 - 0.55 * ((x / W) + 0.7) / 1.5)) continue
                    angle = { px, py -> -0.5 + 0.16 * sin(py * 0.003 + px * 0.002) - 0.1 * (px / W) }
                    steps = rnd(120.0, 300.0).toInt(); t = ((x / W) + 0.7) / 1.5 + rnd(-0.08, 0.08)
                }
                "horizon" -> {
                    x = -20.0; y = H * (0.56 + 0.44 * u) + rnd(-4.0, 4.0)
                    angle = { px, py -> -0.03 + 0.025 * sin(px * 0.005 + py * 0.01) }
                    steps = 400; t = u + rnd(-0.05, 0.05)
                }
                "wave" -> {
                    x = -20.0; y = H * (0.15 + 0.8 * u) + rnd(-6.0, 6.0)
                    angle = { px, _ -> 0.55 * sin(px * 0.0045 + u * 2.2) }
                    steps = 420; t = u + rnd(-0.05, 0.05)
                }
                else -> {
                    val a0 = -PI / 2 + rnd(-1.25, 1.25); val r0 = rnd(0.05, 0.35) * H
                    x = W * 0.5 + cos(a0) * r0; y = H * 1.02 + sin(a0) * r0 * 0.9
                    angle = { _, py -> a0 + 0.15 * sin(py * 0.004) }
                    steps = rnd(40.0, 140.0).toInt(); t = (a0 + PI / 2 + 1.25) / 2.5
                }
            }
            path.rewind(); path.moveTo(x.toFloat(), y.toFloat())
            for (s in 0 until steps) {
                val a = angle(x, y); x += cos(a) * 5; y += sin(a) * 5
                path.lineTo(x.toFloat(), y.toFloat())
                if (x > W + 20 || y < -20 || x < -40) break
            }
            paint.color = mix(colours, t)
            paint.alpha = rnd(90.0, 200.0).toInt()
            paint.strokeWidth = floatArrayOf(1f, 2f, 2f, 3f)[r.nextInt(4)] / 2f
            c.drawPath(path, paint)
        }
        return bmp
    }

    private fun mix(p: IntArray, t0: Double): Int {
        val t = t0.coerceIn(0.0, 0.9999) * (p.size - 1)
        val i = t.toInt(); val f = t - i
        fun ch(v: Int, s: Int) = (v shr s) and 0xFF
        fun m(s: Int) = (ch(p[i], s) + (ch(p[i + 1], s) - ch(p[i], s)) * f).toInt()
        return Color.rgb(m(16), m(8), m(0))
    }
}
