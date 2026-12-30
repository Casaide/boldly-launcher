package casa.cassidy.boldly

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

// Every app's circle icon, ready before anything scrolls. Icons are drawn
// once per app version and kept as PNGs on disk; at start they are decoded
// on background threads straight into GPU memory (hardware bitmaps), so
// drawing one on screen costs nothing on the main thread and never uploads
// a texture mid-scroll.
class IconStore(private val context: Context, val size: Int) {
    private val icons = Icons(context.packageManager)
    private val launcher = context.getSystemService(LauncherApps::class.java)
    private val dir = File(context.cacheDir, "icons").apply { mkdirs() }
    private val ready = ConcurrentHashMap<String, Bitmap>()
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool((Runtime.getRuntime().availableProcessors() - 1).coerceIn(2, 4)) {
        Thread(it, "boldly-icons").apply { priority = Thread.NORM_PRIORITY - 1 }
    }
    private val listeners = mutableListOf<() -> Unit>()
    private var notifyPosted = false

    // What the last warm-up took, for the frame-time readout.
    @Volatile var stats = ""
        private set

    // The dark icon style; set by prepare() once that set is ready.
    @Volatile var dark = false
        private set

    private fun id(app: App, d: Boolean = dark) = app.key + "@" + app.version + (if (d) "d" else "") + (if (filled) "" else "r")

    // Filled discs (the default) or the ringed look: theme's "icons".
    @Volatile var filled = true
        private set

    fun begin(d: Boolean, fill: Boolean = true) { dark = d; filled = fill }

    // A change between filled and ringed: every icon is drawn again.
    fun restyle(fill: Boolean): Boolean {
        if (fill == filled) return false
        filled = fill; ready.clear(); return true
    }

    operator fun get(app: App): Bitmap? = ready[id(app)]

    // Readies every icon in the other style, then switches to it, so a
    // change of look never shows a missing or wrong icon.
    fun prepare(d: Boolean, apps: List<App>, done: () -> Unit) {
        if (d == dark) return done()
        val missing = apps.filter { ready[id(it, d)] == null }
        if (missing.isEmpty()) { dark = d; return done() }
        val left = AtomicInteger(missing.size)
        missing.forEach { app ->
            pool.execute {
                runCatching { load(app, d) ?: draw(app, d) }.getOrNull()?.let { ready[id(app, d)] = it }
                if (left.decrementAndGet() == 0) main.post { dark = d; done() }
            }
        }
    }

    fun listen(l: () -> Unit) { listeners += l }

    // Loads or draws every icon not in memory yet. Listeners hear about new
    // icons at most once a frame while this runs.
    fun warm(apps: List<App>) {
        val d = dark
        val missing = apps.filter { ready[id(it, d)] == null }
        if (missing.isEmpty()) return
        val started = SystemClock.uptimeMillis()
        val left = AtomicInteger(missing.size)
        val drawn = AtomicInteger()
        missing.forEach { app ->
            pool.execute {
                runCatching { load(app, d) ?: draw(app, d).also { drawn.incrementAndGet() } }.getOrNull()?.let {
                    ready[id(app, d)] = it
                    changed()
                }
                if (left.decrementAndGet() == 0) {
                    stats = "${missing.size} icons in ${SystemClock.uptimeMillis() - started} ms (${drawn.get()} drawn new)"
                    changed()
                }
            }
        }
    }

    private fun file(app: App, d: Boolean) = File(dir, app.key.replace('/', '_').replace('#', '_') + "-${app.version}-$size-${Icons.STYLE}${if (filled) "" else "r"}${if (d) "d" else "l"}.png")

    private fun load(app: App, d: Boolean): Bitmap? {
        val f = file(app, d)
        if (!f.exists()) return null
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE }
        return BitmapFactory.decodeFile(f.path, opts)
    }

    private fun draw(app: App, d: Boolean): Bitmap {
        if (app.made) return made(app, d)
        val info = launcher.resolveActivity(Intent(Intent.ACTION_MAIN).setComponent(app.component), app.user)
        val drawable = info?.getIcon(0) ?: context.packageManager.getApplicationIcon(app.pkg)
        val bitmap = icons.circle(app.pkg, size, drawable, app.label, d, filled)
        val f = file(app, d)
        // Older drawings of this app in this style go.
        val stem = f.name.substringBeforeLast("-${app.version}-")
        val tone = f.name.removeSuffix(".png").last()
        dir.listFiles { x -> x.name.startsWith("$stem-") && x.name != f.name && x.name.removeSuffix(".png").last() == tone }?.forEach { it.delete() }
        val tmp = File(f.path + "." + Thread.currentThread().id + ".tmp")
        tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(f)
        return bitmap.copy(Bitmap.Config.HARDWARE, false).also { bitmap.recycle() }
    }

    private fun changed() {
        synchronized(this) {
            if (notifyPosted) return
            notifyPosted = true
        }
        main.postDelayed({
            synchronized(this) { notifyPosted = false }
            listeners.forEach { it() }
        }, 16)
    }

    // An app made from files: a rounded square in the strands colours with
    // its glyph, and a card behind it, so yours read apart from installed ones.
    private fun made(app: App, d: Boolean): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        val s = size.toFloat()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val r = s * 0.24f
        paint.color = if (d) 0xFF2A3560.toInt() else 0xFFFFFFFF.toInt()
        paint.setShadowLayer(s * 0.03f, 0f, s * 0.01f, 0x33000000)
        c.save(); c.rotate(-8f, s / 2, s / 2)
        c.drawRoundRect(s * 0.16f, s * 0.08f, s * 0.92f, s * 0.84f, r, r, paint)
        c.restore()
        paint.clearShadowLayer()
        val colours = Wash.colours(Folder(context).read(d))
        paint.shader = android.graphics.LinearGradient(0f, s, s, 0f, colours, null, android.graphics.Shader.TileMode.CLAMP)
        // One of yours that is on (torch lit): a warm glow around it.
        if (app.routine && app.version == 2L) {
            val glow = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFC23D.toInt(); style = android.graphics.Paint.Style.STROKE; strokeWidth = s * 0.05f; maskFilter = android.graphics.BlurMaskFilter(s * 0.04f, android.graphics.BlurMaskFilter.Blur.NORMAL) }
            c.drawRoundRect(s * 0.08f, s * 0.14f, s * 0.88f, s * 0.94f, r, r, glow)
        }
        c.drawRoundRect(s * 0.1f, s * 0.16f, s * 0.86f, s * 0.92f, r, r, paint)
        paint.shader = null
        context.getDrawable(Glyphs.of(app.glyph))?.mutate()?.let { g ->
            g.setTint(0xFFFFFFFF.toInt())
            val m = (s * 0.3f).toInt()
            g.setBounds((s * 0.1f).toInt() + m - (s * 0.05f).toInt(), (s * 0.16f).toInt() + m - (s * 0.05f).toInt(), (s * 0.86f).toInt() - m + (s * 0.05f).toInt(), (s * 0.92f).toInt() - m + (s * 0.05f).toInt())
            g.draw(c)
        }
        return b.copy(Bitmap.Config.HARDWARE, false).also { b.recycle() }
    }
}
