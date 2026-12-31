package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import java.io.File

// The background picker: Boldly's pictures, the lines it draws, or a photo
// of your own. What you pick shows behind home at once; Cancel puts back
// the old one. Above the choices, the whole picture with the part that
// shows on home and how far it slides for each page beside it. Drag it to
// choose the part that shows on home.
class BackgroundSheet(private val act: HomeActivity) {
    private var chosen = ""
    private var focus = 0.5f
    private var frame: FramePreview? = null
    private var tiles = LinkedHashMap<String, View>()
    private var row: LinearLayout? = null

    fun open() {
        val setup = act.setup
        // The light name: what theme.cue's "background" holds.
        chosen = setup.theme.optString("background", "strands/flight")
        focus = setup.focus
        val look = setup.look
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val preview = FramePreview(act, look).also { frame = it }
        preview.onFocus = { f -> focus = f; act.previewBackground(chosen, focus) }
        box.addView(preview, LinearLayout.LayoutParams(-1, px(150f)).apply { bottomMargin = px(14f) })

        val strip = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; row = this }
        tiles.clear()
        strip.addView(tile("photo", "Your photo"))
        (listOf("strands/flight", "strands/calm", "strands/warp") + Lines.CHOICES.map { "lines/$it" }).forEach { strip.addView(tile(it, null)) }
        // A photo picked before stays offered.
        if (!chosen.startsWith("strands/") && !chosen.startsWith("lines/")) strip.addView(tile(chosen, null), 1)
        box.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; addView(strip) }, LinearLayout.LayoutParams(-1, -2))

        val phoneLive = StrandsWallpaper.isSet(act)
        val phone = switch("Phone wallpaper too", if (phoneLive) "Already follows home" else "Behind your apps, and while the phone starts", phoneLive, !phoneLive)
        val lock = switch("Lock screen too", "The same picture when the phone is locked", act.lockMatching, true)
        // Android keeps the lock screen's own picture when only the phone's
        // wallpaper changes, so asking for the wallpaper asks for the lock too
        // (it can still be switched off).
        phone.second.setOnCheckedChangeListener { _, on -> if (on) lock.second.isChecked = true }
        box.addView(phone.first, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12f) })
        box.addView(lock.first, LinearLayout.LayoutParams(-1, -2))

        mark()
        show()
        act.ask.form("Background", box, "Use this", "Swipe between home and your pages to see it slide.", cancelled = { act.previewBackground(null, 0f) }) {
            act.keepBackground(chosen, focus, if (phoneLive) null else phone.second.isChecked, lock.second.isChecked)
        }
    }

    // Android's photo picker: no permission, only the photo you pick is shared.
    private fun pickPhoto() {
        val pick = if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
            else Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        runCatching { act.startActivityForResult(pick, PHOTO) }.onFailure { act.notice("This phone has no photo picker", null) }
    }

    // The picked photo, copied into the Boldly folder at screen size, so it
    // stays when the original moves and travels with a shared setup.
    fun picked(uri: Uri) = Thread {
        val name = runCatching { copy(uri) }.getOrNull()
        act.main.post {
            if (name == null) { act.notice("Couldn't read that photo", null); return@post }
            row?.let { r -> tile(name, null).also { r.addView(it, 1) } }
            choose(name)
        }
    }.start()

    private fun copy(uri: Uri): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        act.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
        val tall = maxOf(act.resources.displayMetrics.heightPixels, act.resources.displayMetrics.widthPixels).coerceAtMost(2600)
        // Big enough for the screen's height and three screens' width.
        val need = maxOf(1, minOf(bounds.outHeight / tall, bounds.outWidth / (tall * 3 / 2)))
        var sample = 1
        while (sample * 2 <= need) sample *= 2
        val raw = act.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }!!
        val turned = rotate(uri, raw)
        val k = minOf(1f, tall.toFloat() / turned.height)
        val bmp = if (k < 1f) Bitmap.createScaledBitmap(turned, (turned.width * k).toInt(), (turned.height * k).toInt(), true) else turned
        val dir = File(act.folder.dir, "backgrounds").apply { mkdirs() }
        val f = File(dir, "photo-${System.currentTimeMillis()}.jpg")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        // The three newest photos stay (Undo can go back to them), and the one in use.
        val using = act.setup.theme.optString("background")
        dir.listFiles()?.filter { it.name.startsWith("photo-") }?.sortedByDescending { it.name }?.drop(3)?.filter { "backgrounds/${it.name}" != using }?.forEach { it.delete() }
        return "backgrounds/${f.name}"
    }

    // Photos from a camera are often stored sideways, with a note to turn them.
    private fun rotate(uri: Uri, bmp: Bitmap): Bitmap {
        val turn = runCatching {
            act.contentResolver.openInputStream(uri)!!.use { android.media.ExifInterface(it) }
                .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(android.media.ExifInterface.ORIENTATION_NORMAL)
        val deg = when (turn) { android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f; android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f; android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> return bmp }
        return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(deg) }, true)
    }

    private fun choose(name: String) {
        if (name != chosen) focus = 0.5f
        chosen = name
        mark()
        show()
        act.previewBackground(chosen, focus)
    }

    private fun mark() = tiles.forEach { (n, v) ->
        (v.background as? GradientDrawable)?.setStroke(px(if (n == chosen) 3f else 1f), if (n == chosen) act.setup.look.accent else Wash.alpha(act.setup.look.ink, 0.15f))
    }

    // The frame preview's picture, small.
    private fun show() {
        val name = chosen
        val dark = act.setup.dark
        val dir = act.folder.dir
        Thread {
            val bmp = small(name, dark, 480, dir)
            act.main.post { if (chosen == name) frame?.set(bmp, focus, act.pageSides, act.setup.spread) }
        }.start()
    }

    private fun small(name: String, dark: Boolean, height: Int, dir: File): Bitmap? = when {
        name.startsWith("lines/") -> Lines.file(act, name.removePrefix("lines/"), dark, height)?.let { BitmapFactory.decodeFile(it.path) }
        else -> {
            val shown = if (dark) Backgrounds.night(name) else name
            val probe = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            Backgrounds.load(act, shown, dir, dark, probe)
            var s = 1
            while (probe.outHeight / (s * 2) >= height) s *= 2
            Backgrounds.load(act, shown, dir, dark, BitmapFactory.Options().apply { inSampleSize = s })
        }
    }

    private fun tile(name: String, label: String?): View {
        val look = act.setup.look
        val v = FrameLayout(act).apply {
            background = GradientDrawable().apply { cornerRadius = act.dp(16f); setColor(Wash.alpha(look.ink, 0.06f)) }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            layoutParams = LinearLayout.LayoutParams(px(64f), px(112f)).apply { marginEnd = px(8f) }
            setPadding(px(3f), px(3f), px(3f), px(3f))
            contentDescription = label ?: describe(name)
            setOnClickListener { if (name == "photo") pickPhoto() else choose(name) }
        }
        if (name == "photo") {
            v.addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                addView(ImageView(act).apply { setImageResource(R.drawable.g_plus); setColorFilter(look.ink) }, LinearLayout.LayoutParams(px(24f), px(24f)))
                addView(TextView(act).apply { text = label; textSize = 12f; setTextColor(look.ink); gravity = Gravity.CENTER; setPadding(0, px(6f), 0, 0) })
            }, FrameLayout.LayoutParams(-1, -1))
        } else {
            val img = ImageView(act).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply { cornerRadius = act.dp(13f) }
                clipToOutline = true; outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            }
            v.addView(img, FrameLayout.LayoutParams(-1, -1))
            val dark = act.setup.dark
            val dir = act.folder.dir
            Thread { val b = small(name, dark, 240, dir); act.main.post { img.setImageBitmap(b) } }.start()
        }
        tiles[name] = v
        return v
    }

    private fun describe(name: String) = when {
        name.startsWith("strands/") -> "Boldly's " + name.removePrefix("strands/") + " lines"
        name.startsWith("lines/") -> name.removePrefix("lines/").replace('-', ' ') + " lines"
        else -> "Your photo"
    }

    private fun switch(title: String, note: String, on: Boolean, enabled: Boolean): Pair<View, Switch> {
        val look = act.setup.look
        val sw = Switch(act).apply { isChecked = on; isEnabled = enabled }
        val texts = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(act).apply { text = title; textSize = 16f; setTextColor(look.ink) })
            addView(TextView(act).apply { text = note; textSize = 13f; setTextColor(look.soft) })
        }
        val row = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(8f), 0, px(8f))
            alpha = if (enabled) 1f else 0.6f
            addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            addView(sw)
            setOnClickListener { if (enabled) sw.toggle() }
        }
        return row to sw
    }

    private fun px(v: Float) = act.dp(v).toInt()

    companion object {
        const val PHOTO = 33

        // The phone's own wallpaper: the part of the picture that shows on
        // home. Set for the home screen only; Android keeps the lock screen's
        // own picture (copying the old one there first if they were shared),
        // which is why the sheet turns Lock screen too on with it.
        fun setPhone(act: HomeActivity, name: String, dark: Boolean, focus: Float) {
            val art = Backgrounds.load(act, name, act.folder.dir, dark) ?: return
            val size = act.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
            val w = size.width(); val h = size.height()
            val k = maxOf(w.toFloat() / art.width, h.toFloat() / art.height)
            val cw = (w / k).toInt(); val ch = (h / k).toInt()
            val x = ((art.width * focus) - cw / 2f).toInt().coerceIn(0, art.width - cw)
            val y = (art.height - ch) / 2
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(out).drawBitmap(art, Rect(x, y, x + cw, y + ch), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
            WallpaperManager.getInstance(act).setBitmap(out, null, true, WallpaperManager.FLAG_SYSTEM)
        }
    }
}

// The whole picture, small, with the part that shows on home outlined and
// the parts each page beside it shows dashed. Dragging moves home's part.
@SuppressLint("ViewConstructor")
class FramePreview(context: android.content.Context, private val look: Look) : View(context) {
    var onFocus: (Float) -> Unit = {}
    private var bmp: Bitmap? = null
    private var focus = 0.5f
    private var sides = 0 to 0
    private var spread = true
    private val dim = Paint().apply { color = Color.argb(if (look.dark) 150 else 120, 0, 0, 0) }
    private val pic = Paint(Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeWidth = context.dp(2.5f) }
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.argb(220, 255, 255, 255); strokeWidth = context.dp(1.5f); pathEffect = DashPathEffect(floatArrayOf(context.dp(5f), context.dp(4f)), 0f) }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = context.dp(12f); typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL); setShadowLayer(context.dp(3f), 0f, 0f, Color.argb(160, 0, 0, 0)) }

    fun set(b: Bitmap?, f: Float, s: Pair<Int, Int>, sp: Boolean) { bmp = b; focus = f; sides = s; spread = sp; invalidate() }

    // Where things land, in the small picture's pixels.
    private class Plan(val k: Float, val left: Float, val top: Float, val w: Float, val h: Float, val home: Float, val step: Float)

    private fun plan(): Plan? {
        val b = bmp ?: return null
        val dm = resources.displayMetrics
        val sw = dm.widthPixels.toFloat(); val sh = dm.heightPixels.toFloat()
        val f = Paging.frames(b.width, b.height, sw, sh, focus, spread, sides.first, sides.second)
        // The picture as it fills the screen, shrunk to fit here.
        val full = b.width * f.scale; val tall = b.height * f.scale
        val k = minOf((width - context.dp(8f)) / full, height / tall)
        val pw = full * k
        val left = (width - pw) / 2f
        return Plan(k, left, (height - tall * k) / 2f, sw * k, sh * k, left - f.base * k, f.step * k)
    }

    override fun onDraw(c: Canvas) {
        val b = bmp ?: return
        val p = plan() ?: return
        val r = context.dp(10f)
        val all = RectF(p.left, p.top, width - p.left, height - p.top)
        c.save()
        c.clipPath(android.graphics.Path().apply { addRoundRect(all, r, r, android.graphics.Path.Direction.CW) })
        c.drawBitmap(b, null, all, pic)
        c.drawRect(all, dim)
        // Home's part at full brightness.
        val home = RectF(p.home, (height - p.h) / 2f, p.home + p.w, (height + p.h) / 2f)
        c.save(); c.clipRect(home); c.drawBitmap(b, null, all, pic); c.restore()
        c.restore()
        c.drawRoundRect(home, r * 0.6f, r * 0.6f, line)
        c.drawText("Home", home.left + context.dp(8f), home.bottom - context.dp(8f), label)
        // Each page's part, if the picture slides.
        if (p.step > 1f) {
            for (i in 1..sides.first) { val x = p.home - i * p.step; c.drawRoundRect(RectF(x, home.top + i * context.dp(4f), x + p.w, home.bottom - i * context.dp(4f)), r * 0.6f, r * 0.6f, dash) }
            for (i in 1..sides.second) { val x = p.home + i * p.step; c.drawRoundRect(RectF(x, home.top + i * context.dp(4f), x + p.w, home.bottom - i * context.dp(4f)), r * 0.6f, r * 0.6f, dash) }
            if (sides.first > 0) c.drawText("Page", p.home - sides.first * p.step + context.dp(8f), home.top + context.dp(18f), label)
            if (sides.second > 0) { val t = "Page"; c.drawText(t, p.home + sides.second * p.step + p.w - label.measureText(t) - context.dp(8f), home.top + context.dp(18f), label) }
        }
    }

    private var lastX = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val b = bmp ?: return false
        val p = plan() ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastX = e.x; parent.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> {
                val pw = width - 2 * p.left
                val dm = resources.displayMetrics
                // Only as far as the picture goes: past its edge nothing moves.
                val f = Paging.frames(b.width, b.height, dm.widthPixels.toFloat(), dm.heightPixels.toFloat(), (focus + (e.x - lastX) / pw).coerceIn(0f, 1f), spread, sides.first, sides.second)
                focus = (dm.widthPixels / 2f - f.base) / (b.width * f.scale)
                lastX = e.x
                invalidate()
                onFocus(focus)
            }
        }
        return b.width > 0
    }
}
