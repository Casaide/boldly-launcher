package casa.cassidy.boldly

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.WindowManager
import java.io.File

// The lock screen shows home's own picture, cropped the way home crops it,
// so unlocking reads as one picture. Set only when the person asks; kept in
// step with Look after that, and given up if anything else changes it.
class LockScreen(private val context: Context) {
    private val wm = WallpaperManager.getInstance(context)
    private val prefs = context.getSharedPreferences("lock", Context.MODE_PRIVATE)
    private val kept = File(context.filesDir, "lock-before.png")

    val matching get() = prefs.getBoolean("on", false) && ours()
    val canKeep get() = kept.exists() || runCatching { wm.getWallpaperFile(WallpaperManager.FLAG_LOCK)?.close() ?: wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)?.close(); true }.getOrDefault(false)

    // Someone else set the lock picture since we did: stop following Look.
    private fun ours() = prefs.getInt("id", -1).let { it < 0 || it == wm.getWallpaperId(WallpaperManager.FLAG_LOCK) }

    // Asked for now: it takes over whatever is there, even if the lock
    // picture changed since an earlier match (a stale id stopped it before).
    fun match(name: String, dir: File, dark: Boolean) {
        if (!matching) keep()
        prefs.edit().putBoolean("on", true).putString("key", "").remove("id").apply()
        follow(name, dir, dark)
        check(matching) { "Android didn't take the lock screen picture" }
    }

    // On every apply: sets it again only when the picture or the screen size changed.
    fun follow(name: String, dir: File, dark: Boolean) {
        if (!prefs.getBoolean("on", false)) return
        if (!ours()) { prefs.edit().putBoolean("on", false).apply(); return }
        val size = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val key = "$name ${if (dark && name.startsWith("lines/")) "dark " else ""}${size.width()}x${size.height()}"
        if (prefs.getString("key", "") == key) return
        val art = Backgrounds.load(context, name, dir, dark) ?: return
        val id = wm.setBitmap(crop(art, size.width(), size.height()), null, true, WallpaperManager.FLAG_LOCK)
        check(id > 0) { "Android didn't take the lock screen picture" }
        prefs.edit().putString("key", key).putInt("id", id).apply()
    }

    // Back to what was there before, or to the home-screen wallpaper if it couldn't be kept.
    fun undo() {
        prefs.edit().putBoolean("on", false).putString("key", "").remove("id").apply()
        if (kept.exists()) { kept.inputStream().use { wm.setStream(it, null, true, WallpaperManager.FLAG_LOCK) }; kept.delete() }
        else wm.clear(WallpaperManager.FLAG_LOCK)
    }

    // The current lock picture (or the shared one), if Android lets us read it.
    private fun keep() = runCatching {
        (wm.getWallpaperFile(WallpaperManager.FLAG_LOCK) ?: wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM))?.use { fd ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).use { i -> kept.outputStream().use { i.copyTo(it) } }
        }
    }

    // Centre crop, as home's background does.
    private fun crop(src: Bitmap, w: Int, h: Int): Bitmap {
        val s = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
        val cw = (w / s).toInt(); val ch = (h / s).toInt()
        val x = (src.width - cw) / 2; val y = (src.height - ch) / 2
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawBitmap(src, Rect(x, y, x + cw, y + ch), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }
}
