package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil

// Something on home or in the dock. index is its place in home.json's items
// (or dock.json's apps), so an edit changes the right entry even when the
// file lists apps that aren't on this phone.
sealed class Tile(val index: Int, val w: Int, val h: Int) {
    abstract val key: String
    class AppTile(val app: App, index: Int, w: Int = 1, h: Int = 1) : Tile(index, w, h) { override val key = "app:${app.key}" }
    class FolderTile(val name: String, val apps: List<App>, index: Int) : Tile(index, 1, 1) { override val key = "folder:$index:$name" }
    class WidgetTile(val item: JSONObject, index: Int, w: Int, h: Int, val id: String) : Tile(index, w, h) { override val key = "widget:$id" }
    // A routine (Yours): a saved row of abilities, run with a tap.
    class RoutineTile(val name: String, val title: String, val glyph: String, index: Int, val lit: Boolean? = null) : Tile(index, 1, 1) { override val key = "routine:$name" }
    // The gap where a dragged thing will land.
    class Gap(w: Int, h: Int) : Tile(-1, w, h) { override val key = "gap" }
}

// Where a drag started.
sealed class Source {
    object All : Source()
    class Home(val index: Int) : Source()
    class Dock(val index: Int) : Source()
    class InFolder(val folder: Int, val i: Int) : Source()
}

// Tap, hold, then drag: the touch rules every app shares. A hold opens the
// menu; moving on after the hold lifts the app and the menu goes.
class HoldDrag(
    private val view: View,
    private val tap: () -> Unit,
    private val hold: () -> Unit,
    private val lift: (Float, Float) -> Boolean,
    private val move: (Float, Float) -> Unit,
    private val drop: (Float, Float) -> Unit,
    private val cancel: () -> Unit,
    private val pressed: (Boolean) -> Unit = {},
) {
    private val slop = ViewConfiguration.get(view.context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var state = 0 // 0 idle, 1 pressed, 2 held, 3 dragging
    private val onHold = Runnable {
        if (state != 1) return@Runnable
        state = 2
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        view.parent?.requestDisallowInterceptTouchEvent(true)
        pressed(false)
        hold()
    }

    val active get() = state != 0

    fun down(e: MotionEvent) {
        downX = e.rawX; downY = e.rawY; state = 1
        view.postDelayed(onHold, ViewConfiguration.getLongPressTimeout().toLong())
        view.postDelayed({ if (state == 1) pressed(true) }, ViewConfiguration.getTapTimeout().toLong())
    }

    // Returns false once the touch is no longer this view's.
    fun touch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val far = abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop
                when (state) {
                    1 -> if (far) { reset(); return false }
                    2 -> if (far && lift(e.rawX, e.rawY)) state = 3
                    3 -> move(e.rawX, e.rawY)
                }
            }
            MotionEvent.ACTION_UP -> {
                val was = state
                reset()
                when (was) {
                    1 -> { view.playSoundEffect(android.view.SoundEffectConstants.CLICK); tap() }
                    3 -> drop(e.rawX, e.rawY)
                }
            }
            MotionEvent.ACTION_CANCEL -> { val was = state; reset(); if (was == 3) cancel() }
        }
        return true
    }

    private fun reset() {
        view.removeCallbacks(onHold)
        if (state == 1) pressed(false)
        state = 0
    }
}

// Shared drawing for one app-sized cell: icon, then its label.
class CellPaint(context: Context, val iconSize: Int, look: Look) {
    val gap = context.dp(8f).toInt()
    val padTop = context.dp(10f).toInt()
    val padBottom = context.dp(12f).toInt()
    val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = context.sp(12.5f)
        color = look.ink
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    val ascent = text.fontMetrics.ascent
    val lineHeight = ceil(text.fontMetrics.let { it.descent - it.ascent }).toInt()
    fun height(labels: Boolean) = padTop + iconSize + (if (labels) gap + lineHeight else 0) + padBottom
    val icon = Paint(Paint.FILTER_BITMAP_FLAG)
    val dim = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 140 }
    var look = look
        set(v) { field = v; text.color = v.ink }
}

// One app on home or in the dock.
@SuppressLint("ViewConstructor")
class AppTileView(context: Context, private val icons: IconStore, private val cell: CellPaint, var tile: Tile.AppTile, var labels: Boolean) : View(context) {
    var press: HoldDrag? = null
    private var down = false
    private var cut: String? = null
    var into = false
        set(v) { if (field != v) { field = v; animate().scaleX(if (v) 1.12f else 1f).scaleY(if (v) 1.12f else 1f).setDuration(140).start() } }

    fun bind(t: Tile.AppTile, labels: Boolean) {
        if (t.app.label != tile.app.label || labels != this.labels) cut = null
        tile = t; this.labels = labels
        contentDescription = t.app.label
        invalidate()
    }

    fun iconRect(): Rect {
        val x = (width - cell.iconSize) / 2
        return Rect(x, cell.padTop, x + cell.iconSize, cell.padTop + cell.iconSize)
    }

    override fun onDraw(canvas: Canvas) {
        val r = iconRect()
        icons[tile.app]?.let { canvas.drawBitmap(it, r.left.toFloat(), r.top.toFloat(), if (down) cell.dim else cell.icon) }
        if (!labels) return
        val label = cut ?: TextUtils.ellipsize(tile.app.label, cell.text, width - cell.gap.toFloat(), TextUtils.TruncateAt.END).toString().also { cut = it }
        canvas.drawText(label, width / 2f, r.bottom + cell.gap - cell.ascent, cell.text)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { cut = null }

    fun pressed(on: Boolean) { down = on; invalidate() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val p = press ?: return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { p.down(e); return true }
        return p.touch(e)
    }
}

// A routine of yours: a rounded square in the strands' colours, with the
// glyph of what it does first, so it never looks like an app.
@SuppressLint("ViewConstructor")
class RoutineTileView(context: Context, private val cell: CellPaint, var tile: Tile.RoutineTile, var labels: Boolean, private val strands: IntArray) : View(context) {
    var press: HoldDrag? = null
    private var down = false
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val back = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val glyph = context.getDrawable(Glyphs.of(tile.glyph))!!.mutate().apply { setTint(Color.WHITE) }

    init { contentDescription = "${tile.title}, yours" }

    fun bind(t: Tile.RoutineTile, labels: Boolean) { tile = t; this.labels = labels; contentDescription = "${t.title}, yours"; invalidate() }

    fun iconRect(): Rect {
        val x = (width - cell.iconSize) / 2
        return Rect(x, cell.padTop, x + cell.iconSize, cell.padTop + cell.iconSize)
    }

    override fun onDraw(canvas: Canvas) {
        val r = iconRect()
        val s = cell.iconSize.toFloat()
        val rad = s * 0.3f
        // A card peeking out behind, then the square.
        back.color = Color.argb(if (cell.look.dark) 90 else 110, Color.red(strands[1]), Color.green(strands[1]), Color.blue(strands[1]))
        box.set(r.left + s * 0.14f, r.top - s * 0.02f, r.right + s * 0.02f, r.bottom - s * 0.14f)
        canvas.drawRoundRect(box, rad, rad, back)
        fill.shader = android.graphics.LinearGradient(r.left.toFloat(), r.bottom.toFloat(), r.right.toFloat(), r.top.toFloat(), strands, null, android.graphics.Shader.TileMode.CLAMP)
        fill.alpha = if (down) 160 else 255
        box.set(r.left.toFloat(), r.top + s * 0.08f, r.right - s * 0.08f, r.bottom.toFloat())
        canvas.drawRoundRect(box, rad, rad, fill)
        // Its thing is on now (the torch): a warm light around it.
        if (tile.lit == true) {
            glow.color = Color.argb(150, 255, 214, 102)
            glow.style = Paint.Style.STROKE; glow.strokeWidth = s * 0.07f
            canvas.drawRoundRect(box.left - s * 0.05f, box.top - s * 0.05f, box.right + s * 0.05f, box.bottom + s * 0.05f, rad * 1.15f, rad * 1.15f, glow)
        }
        val g = (s * 0.42f).toInt()
        val cx = box.centerX().toInt(); val cy = box.centerY().toInt()
        glyph.setBounds(cx - g / 2, cy - g / 2, cx + g / 2, cy + g / 2)
        glyph.draw(canvas)
        if (!labels) return
        val label = TextUtils.ellipsize(tile.title, cell.text, width - cell.gap.toFloat(), TextUtils.TruncateAt.END).toString()
        canvas.drawText(label, width / 2f, r.bottom + cell.gap - cell.ascent, cell.text)
    }

    fun pressed(on: Boolean) { down = on; invalidate() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val p = press ?: return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { p.down(e); return true }
        return p.touch(e)
    }
}

object Glyphs {
    fun of(name: String) = when (name) {
        "torch" -> R.drawable.g_torch
        "timer" -> R.drawable.g_timer
        "alarm" -> R.drawable.g_alarm
        "battery" -> R.drawable.g_battery
        "play" -> R.drawable.g_play
        "video" -> R.drawable.g_video
        "qr" -> R.drawable.g_qr
        "volume" -> R.drawable.g_volume
        "bell" -> R.drawable.g_bell
        "app" -> R.drawable.g_app
        "file" -> R.drawable.g_file
        "link" -> R.drawable.g_link
        "folder" -> R.drawable.g_folder
        "if" -> R.drawable.g_if
        "playground" -> R.drawable.g_playground
        // The kit's capabilities
        "bluetooth" -> R.drawable.g_bluetooth
        "calendar" -> R.drawable.g_calendar
        "chance" -> R.drawable.g_chance
        "list" -> R.drawable.g_list
        "plus" -> R.drawable.g_plus
        "look" -> R.drawable.g_look
        "home" -> R.drawable.g_home
        "widget" -> R.drawable.g_widget
        "code" -> R.drawable.g_code
        "mic" -> R.drawable.g_mic
        "net" -> R.drawable.g_net
        "nfc" -> R.drawable.g_nfc
        "number" -> R.drawable.g_number
        "person" -> R.drawable.g_person
        "phone" -> R.drawable.g_phone
        "place" -> R.drawable.g_place
        "screen" -> R.drawable.g_screen
        "sensor" -> R.drawable.g_sensor
        "speak" -> R.drawable.g_speak
        "text" -> R.drawable.g_text
        "vibrate" -> R.drawable.g_vibrate
        "wifi" -> R.drawable.g_wifi
        "clock" -> R.drawable.g_timer
        "sound" -> R.drawable.g_volume
        else -> R.drawable.g_routine
    }
}

// A folder: up to four of its apps, small, inside one ring.
@SuppressLint("ViewConstructor")
class FolderTileView(context: Context, private val icons: IconStore, private val cell: CellPaint, var tile: Tile.FolderTile, var labels: Boolean) : View(context) {
    var press: HoldDrag? = null
    private var down = false
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = cell.iconSize / 30f }
    private val dst = RectF()
    var into = false
        set(v) { if (field != v) { field = v; animate().scaleX(if (v) 1.12f else 1f).scaleY(if (v) 1.12f else 1f).setDuration(140).start() } }

    fun bind(t: Tile.FolderTile, labels: Boolean) { tile = t; this.labels = labels; contentDescription = "${t.name}, folder"; invalidate() }

    fun iconRect(): Rect {
        val x = (width - cell.iconSize) / 2
        return Rect(x, cell.padTop, x + cell.iconSize, cell.padTop + cell.iconSize)
    }

    override fun onDraw(canvas: Canvas) {
        val r = iconRect()
        val s = cell.iconSize.toFloat()
        fill.color = if (cell.look.dark) Wash.blend(Icons.NIGHT_FILL, cell.look.ink, 0.08f) else 0xF2FFFFFF.toInt()
        ring.color = Color.argb(110, Color.red(cell.look.ink), Color.green(cell.look.ink), Color.blue(cell.look.ink))
        canvas.drawCircle(r.exactCenterX(), r.exactCenterY(), s / 2 - ring.strokeWidth / 2, fill)
        canvas.drawCircle(r.exactCenterX(), r.exactCenterY(), s / 2 - ring.strokeWidth / 2, ring)
        val mini = s * 0.34f
        val gap = s * 0.04f
        tile.apps.take(4).forEachIndexed { i, app ->
            val bmp = icons[app] ?: return@forEachIndexed
            val cx = r.exactCenterX() + (if (i % 2 == 0) -1 else 1) * (mini / 2 + gap / 2)
            val cy = r.exactCenterY() + (if (i < 2) -1 else 1) * (mini / 2 + gap / 2)
            dst.set(cx - mini / 2, cy - mini / 2, cx + mini / 2, cy + mini / 2)
            canvas.drawBitmap(bmp, null, dst, if (down) cell.dim else cell.icon)
        }
        if (!labels) return
        val label = TextUtils.ellipsize(tile.name, cell.text, width - cell.gap.toFloat(), TextUtils.TruncateAt.END).toString()
        canvas.drawText(label, width / 2f, r.bottom + cell.gap - cell.ascent, cell.text)
    }

    fun pressed(on: Boolean) { down = on; invalidate() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val p = press ?: return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { p.down(e); return true }
        return p.touch(e)
    }
}
