package casa.cassidy.boldly

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.io.File
import kotlin.math.PI
import kotlin.math.roundToInt

// Home's moving lines as the phone's own wallpaper, so switching apps and
// the lock screen show the same picture as home. Only ever set by the person,
// through Android's own preview. The picture follows theme.cue (background,
// Look light or dark) and the lines slide the way home's do, using the same
// shader. They move only while the wallpaper is on screen, at about 30
// frames a second; with the screen off, behind an app, in battery saver, with
// Android's animations off, or with drift "off", it is one still picture.
class StrandsWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = Lines()

    companion object {
        fun component(context: Context) = ComponentName(context, StrandsWallpaper::class.java)
        fun isSet(context: Context) = WallpaperManager.getInstance(context).wallpaperInfo?.component == component(context)
    }

    inner class Lines : Engine() {
        private val main = Handler(Looper.getMainLooper())
        private val shader = if (Build.VERSION.SDK_INT >= 33) runCatching { RuntimeShader(StrandsView.AGSL) }.getOrNull() else null
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val power = getSystemService(PowerManager::class.java)
        private var picture: Bitmap? = null
        private var name = ""
        private var flowing = true
        private var shown = false
        private var w = 0
        private var h = 0
        private var t = 0f
        private var last = 0L
        private val tick = Runnable { frame() }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            BootLog.mark("wallpaper engine created")
            setTouchEventsEnabled(false)
            setOffsetNotificationsEnabled(false)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            w = width; h = height
            fit(); frame()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            shown = visible
            main.removeCallbacks(tick)
            if (visible) { load(); last = 0L; frame() }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            shown = false
            main.removeCallbacks(tick)
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            main.removeCallbacks(tick)
            super.onDestroy()
        }

        override fun onComputeColors(): WallpaperColors? = picture?.let { WallpaperColors.fromBitmap(it) }

        // The picture home shows now: theme background, light or dark. After
        // a restart, before the first unlock, the Boldly folder can't be read
        // yet: then it's the copy kept from last time in storage Android opens
        // at boot (or Boldly's own lines), never Android's default picture.
        private fun load() {
            BootLog.mark("wallpaper load unlocked=${getSystemService(android.os.UserManager::class.java)?.isUserUnlocked}")
            val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val early = getSystemService(android.os.UserManager::class.java)?.isUserUnlocked == false
            val kept = createDeviceProtectedStorageContext()
            if (early) {
                val look = kept.getSharedPreferences("wallpaper", MODE_PRIVATE)
                val dark = look.getBoolean("dark", night)
                flowing = look.getBoolean("flowing", true)
                val key = "early $dark"
                if (key == name && picture != null) return
                picture = runCatching { BitmapFactory.decodeFile(File(kept.filesDir, "wallpaper-${if (dark) "dark" else "light"}.jpg").path) }.getOrNull()
                    ?: assets.open(if (dark) "strands/flight-night.jpg" else "strands/flight.jpg").use { BitmapFactory.decodeStream(it) }
                name = key
                fit()
                return
            }
            val folder = runCatching { Folder(this@StrandsWallpaper) }.getOrNull()
            val setup = runCatching { folder?.read(night) }.getOrNull()
            val drift = setup?.theme?.opt("drift")
            val mode = (drift as? org.json.JSONObject)?.opt("mode") ?: drift
            val want = setup?.background ?: "strands/flight"
            // A person's own picture stays still; only Boldly's lines flow.
            flowing = mode != false && mode != "off" && Backgrounds.flows(want)
            val dark = setup?.dark ?: night
            val key = want + if (dark) " dark" else ""
            if (key == name && picture != null) return
            val bmp = Backgrounds.loadOr(this@StrandsWallpaper, want, folder?.dir ?: filesDir, dark)
            picture = bmp; name = key
            fit()
            notifyColorsChanged()
            keep(kept, bmp, dark)
        }

        // A copy for the next restart, as the screen shows it.
        private fun keep(kept: Context, bmp: Bitmap, dark: Boolean) {
            val flows = flowing
            Thread {
                runCatching {
                    val f = File(kept.filesDir, "wallpaper-${if (dark) "dark" else "light"}.jpg")
                    val tmp = File(f.path + ".tmp")
                    tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                    tmp.renameTo(f)
                    kept.getSharedPreferences("wallpaper", MODE_PRIVATE).edit().putBoolean("dark", dark).putBoolean("flowing", flows).apply()
                }
            }.start()
        }

        private val cover = Matrix()

        // Centre crop, as home does.
        private fun fit() {
            val bmp = picture ?: return
            if (w == 0 || h == 0) return
            val k = maxOf(w / bmp.width.toFloat(), h / bmp.height.toFloat())
            cover.setScale(k, k)
            cover.postTranslate((w - bmp.width * k) / 2f, (h - bmp.height * k) / 2f)
            if (Build.VERSION.SDK_INT >= 33) shader?.setInputShader("img", BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(cover); filterMode = BitmapShader.FILTER_MODE_LINEAR })
        }

        private fun moving() = shown && flowing && shader != null && !power.isPowerSaveMode && android.animation.ValueAnimator.areAnimatorsEnabled()

        private fun frame() {
            val bmp = picture ?: return
            if (w == 0 || h == 0) return
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 0f else ((now - last) / 1000f).coerceAtMost(0.05f)
            last = now
            t = (t + dt) % 60f
            val move = moving()
            val canvas: Canvas = runCatching { surfaceHolder.lockHardwareCanvas() }.getOrNull() ?: return
            try {
                val s = shader
                if (Build.VERSION.SDK_INT >= 33 && move && s != null) {
                    val f = StrandsView.GENTLE
                    val d = resources.displayMetrics.density
                    val waves = (60f / f.pace).roundToInt().coerceAtLeast(1)
                    s.setFloatUniform("flow", f.flow, (2 * PI * waves / 60.0).toFloat(), (2 * PI * maxOf(1, waves / 3) / 60.0).toFloat())
                    s.setFloatUniform("t", t)
                    s.setFloatUniform("feel", 0f, f.speed, f.width, f.reach)
                    s.setFloatUniform("settle", f.settle)
                    s.setFloatUniform("sweep", 0f)
                    s.setFloatUniform("unit", d)
                    s.setFloatUniform("rip", 0f, 0f, 99f)
                    paint.shader = s
                    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
                } else {
                    paint.shader = null
                    canvas.drawBitmap(bmp, srcCrop(bmp), Rect(0, 0, w, h), paint)
                }
            } finally {
                runCatching { surfaceHolder.unlockCanvasAndPost(canvas) }
            }
            main.removeCallbacks(tick)
            if (move) main.postDelayed(tick, 33)
        }

        private fun srcCrop(bmp: Bitmap): Rect {
            val k = maxOf(w / bmp.width.toFloat(), h / bmp.height.toFloat())
            val cw = (w / k).toInt(); val ch = (h / k).toInt()
            val x = (bmp.width - cw) / 2; val y = (bmp.height - ch) / 2
            return Rect(x, y, x + cw, y + ch)
        }
    }
}
