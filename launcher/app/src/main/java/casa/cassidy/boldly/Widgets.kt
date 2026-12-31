package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

// Widgets on home: Android widgets from other apps (the Claude app's
// included), hosted here, and widgets Claude makes as files in widgets/.
// Plus the Add widget picker: each widget shown as it will really look on
// your background, Claude-made ones first, then by app.
class Widgets(private val act: HomeActivity, private val icons: IconStore, private val store: AppStore, private val files: Folder, val live: Live) {
    val manager: AppWidgetManager = AppWidgetManager.getInstance(act)
    val host = AppWidgetHost(act, 0xB01D)
    private var pending: ((Int?) -> Unit)? = null
    private var pendingId = -1
    private var pendingInfo: AppWidgetProviderInfo? = null

    fun start() = runCatching { host.startListening() }
    fun stop() = runCatching { host.stopListening() }

    // Cells a provider asks for, on Boldly's 4-column grid.
    fun cells(info: AppWidgetProviderInfo, cellW: Float, cellH: Int): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= 31 && info.targetCellWidth > 0) return info.targetCellWidth.coerceIn(1, 4) to info.targetCellHeight.coerceIn(1, 4)
        val d = act.resources.displayMetrics.density
        val w = ((info.minWidth * d) / cellW + 0.99f).toInt().coerceIn(1, 4)
        val h = ((info.minHeight * d) / cellH + 0.99f).toInt().coerceIn(1, 4)
        return w to h
    }

    // Binds a new widget: Android asks the person the first time an app's
    // widget is added, then the widget's own setup screen may open. done
    // gets the id, or null if it was cancelled.
    fun bind(info: AppWidgetProviderInfo, done: (Int?) -> Unit) {
        val id = host.allocateAppWidgetId()
        pending = done; pendingId = id; pendingInfo = info
        val ok = runCatching { manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) }.getOrDefault(false)
        if (ok) configure() else act.startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile), BIND)
    }

    private fun configure() {
        val info = pendingInfo
        if (info?.configure != null && (Build.VERSION.SDK_INT < 28 || info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL == 0)) {
            runCatching { host.startAppWidgetConfigureActivityForResult(act, pendingId, 0, CONFIGURE, null) }.onFailure { finish(true) }
        } else finish(true)
    }

    private fun finish(ok: Boolean) {
        val done = pending ?: return
        pending = null
        if (!ok) host.deleteAppWidgetId(pendingId)
        done(if (ok) pendingId else null)
    }

    fun result(code: Int, ok: Boolean): Boolean {
        when (code) {
            BIND -> if (ok) configure() else finish(false)
            CONFIGURE -> finish(ok)
            else -> return false
        }
        return true
    }

    fun delete(id: Int) = runCatching { host.deleteAppWidgetId(id) }

    // The view for an Android widget on home, or null if it's gone.
    fun hostView(item: JSONObject): AppWidgetHostView? {
        val id = item.optInt("id", -1)
        val info = manager.getAppWidgetInfo(id) ?: return null
        return host.createView(act.applicationContext, id, info).apply { setPadding(0, 0, 0, 0) }
    }

    fun spec(name: String): JSONObject? = if (Regex("^[\\w-]+$").matches(name)) files.widget(name) else null

    fun names(): List<String> = File(files.dir, "widgets").listFiles { f -> f.name.endsWith(".json") || f.name.endsWith(".cue") }?.map { stem(it.name) }?.distinct()?.sorted().orEmpty()

    // Tells a hosted widget its real size, so it lays itself out for it.
    fun sized(v: AppWidgetHostView, wPx: Int, hPx: Int) {
        val d = act.resources.displayMetrics.density
        val w = wPx / d
        val h = hPx / d
        if (Build.VERSION.SDK_INT >= 31) v.updateAppWidgetSize(Bundle(), listOf(SizeF(w, h)))
        else @Suppress("DEPRECATION") v.updateAppWidgetSize(null, w.toInt(), h.toInt(), w.toInt(), h.toInt())
    }

    companion object {
        const val BIND = 11
        const val CONFIGURE = 12
    }
}

// A widget on home: holds an Android widget or a Claude-made one. A hold
// opens its menu and, moved on, lifts it; taps go to the widget.
@SuppressLint("ViewConstructor")
class WidgetFrame(context: Context, var tile: Tile.WidgetTile, val content: View) : FrameLayout(context) {
    var onHold: (Rect) -> Unit = {}
    var onLift: (Float, Float) -> Boolean = { _, _ -> false }
    var onMove: (Float, Float) -> Unit = { _, _ -> }
    var onDrop: (Float, Float) -> Unit = { _, _ -> }
    var onCancel: () -> Unit = {}
    var onSized: (Int, Int) -> Unit = { _, _ -> }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var state = 0 // 0 idle, 1 down, 2 held (stolen), 3 dragging
    private val hold = Runnable {
        if (state != 1) return@Runnable
        state = 2
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        parent?.requestDisallowInterceptTouchEvent(true)
        val loc = IntArray(2).also { getLocationOnScreen(it) }
        onHold(Rect(loc[0], loc[1], loc[0] + width, loc[1] + height))
    }

    init {
        val m = context.dp(4f).toInt()
        addView(content, LayoutParams(-1, -1).apply { setMargins(m, m, m, m) })
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = onSized(w - context.dp(8f).toInt(), h - context.dp(8f).toInt())

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; state = 1; postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong()) }
            MotionEvent.ACTION_MOVE -> if (state == 1 && (abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop)) { removeCallbacks(hold); state = 0 }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { removeCallbacks(hold); if (state != 2) state = 0 }
        }
        return state >= 2
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> when (state) {
                2 -> if ((abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop) && onLift(e.rawX, e.rawY)) state = 3
                3 -> onMove(e.rawX, e.rawY)
            }
            MotionEvent.ACTION_UP -> { if (state == 3) onDrop(e.rawX, e.rawY); state = 0 }
            MotionEvent.ACTION_CANCEL -> { if (state == 3) onCancel(); state = 0 }
        }
        return true
    }

    fun picture(): Bitmap {
        val b = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        draw(Canvas(b))
        return b
    }
}

// A box painted with the home background as it lies on the screen, so a
// widget preview sits on the same strands it will sit on at home.
class WallDrawable(private val wall: Bitmap?, private val screenW: Int, private val screenH: Int, private val radius: Float, private val paper: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val r = RectF()

    override fun draw(canvas: Canvas) {
        r.set(bounds)
        if (wall == null) { paint.shader = null; paint.color = paper; canvas.drawRoundRect(r, radius, radius, paint); return }
        val scale = maxOf(screenW / wall.width.toFloat(), screenH / wall.height.toFloat())
        val m = Matrix().apply {
            setScale(scale, scale)
            // The lower middle of the screen, where widgets live.
            postTranslate(-(wall.width * scale - screenW) / 2 - (screenW - bounds.width()) / 2f + bounds.left, -(screenH * 0.58f) + bounds.top)
        }
        paint.shader = BitmapShader(wall, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(m) }
        canvas.drawRoundRect(r, radius, radius, paint)
    }

    override fun setAlpha(a: Int) { paint.alpha = a }
    override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Drawable") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

// The Add widget picker, a sheet from the bottom. Previews load as they
// scroll into view. Tap one to add it at the end of home; hold and drag to
// put it in place.
class Picker(
    private val act: HomeActivity,
    private val widgets: Widgets,
    private val icons: IconStore,
    private val store: AppStore,
    private val look: Look,
    private val strands: IntArray,
    private val wall: Bitmap?,
    private val cellW: Float,
    private val cellH: Int,
    private val made: (String) -> View,
    private val add: (JSONObject, AppWidgetProviderInfo?) -> Unit,
    private val lift: (JSONObject, AppWidgetProviderInfo?, View, Float, Float) -> Boolean,
    private val move: (Float, Float) -> Unit,
    private val drop: (Float, Float) -> Unit,
    private val cancel: () -> Unit,
) {
    private val loaders = ArrayList<Pair<View, () -> Unit>>()
    lateinit var root: FrameLayout
    private lateinit var scroll: ScrollView

    fun build(onHome: Set<String>, title: String = "Add a widget", close: () -> Unit): FrameLayout {
        val c = act
        val sheet = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = Wash.panel(c, look, strands, c.dp(28f))
            elevation = c.dp(12f)
            setPadding(0, c.dp(18f).toInt(), 0, 0)
            isClickable = true
        }
        sheet.addView(TextView(c).apply {
            text = title
            textSize = 22f
            setTextColor(look.ink)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(c.dp(22f).toInt(), 0, 0, c.dp(8f).toInt())
        })
        val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, c.dp(28f).toInt()) }
        scroll = ScrollView(c).apply {
            isVerticalScrollBarEnabled = false
            addView(list)
            setOnScrollChangeListener { _, _, _, _, _ -> loadVisible() }
        }
        sheet.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // Made with Claude: the files in widgets/.
        val mine = widgets.names().filter { "g:$it" !in onHome }
        if (mine.isNotEmpty()) {
            list.addView(heading("Made for you"))
            mine.forEach { name ->
                val spec = widgets.spec(name) ?: return@forEach
                val size = spec.optJSONArray("size")
                val w = size?.optInt(0, 4)?.coerceIn(1, 4) ?: 4
                val h = size?.optInt(1, 1)?.coerceIn(1, 4) ?: 1
                val item = JSONObject().put("widget", name).put("size", JSONArray().put(w).put(h))
                list.addView(preview(spec.optString("title", name), w, h, item, null) { box -> box.addView(made(name), FrameLayout.LayoutParams(-1, -1).apply { val m = c.dp(4f).toInt(); setMargins(m, m, m, m) }) })
            }
        }

        // Android widgets, grouped by app, apps A to Z.
        val providers = runCatching { widgets.manager.installedProviders }.getOrDefault(emptyList())
        val byApp = providers.groupBy { it.provider.packageName }.mapNotNull { (pkg, infos) -> store.find(pkg)?.let { it to infos } }.sortedBy { it.first.label.lowercase() }
        byApp.forEach { (app, infos) ->
            list.addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(c.dp(22f).toInt(), c.dp(20f).toInt(), 0, c.dp(6f).toInt())
                val s = c.dp(26f).toInt()
                addView(ImageView(c).apply { setImageBitmap(icons[app]) }, LinearLayout.LayoutParams(s, s))
                addView(TextView(c).apply { text = app.label; textSize = 16f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setPadding(c.dp(10f).toInt(), 0, 0, 0) })
            })
            val row = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(c.dp(10f).toInt(), 0, c.dp(10f).toInt(), 0); gravity = Gravity.TOP }
            // An app that calls several widgets by one name: their sizes tell them apart.
            val names = infos.map { it.loadLabel(act.packageManager) }
            infos.forEachIndexed { k, info ->
                val (w, h) = widgets.cells(info, cellW, cellH)
                val item = JSONObject().put("android", info.provider.flattenToShortString()).put("size", JSONArray().put(w).put(h))
                val label = if (names.count { it == names[k] } > 1) "${names[k]} · $w×$h" else names[k]
                row.addView(preview(label, w, h, item, info) { box -> previewOf(info, box) })
            }
            list.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(row) })
        }
        if (mine.isEmpty() && byApp.isEmpty()) list.addView(TextView(c).apply { text = "No widgets on this phone yet."; setTextColor(look.soft); setPadding(c.dp(22f).toInt(), c.dp(12f).toInt(), 0, 0) })

        root = SwipeScrim(c, close).apply {
            setBackgroundColor(0x40101626)
            addView(sheet, FrameLayout.LayoutParams(-1, (c.resources.displayMetrics.heightPixels * 0.78f).toInt(), Gravity.BOTTOM))
        }
        root.post { loadVisible() }
        return root
    }

    private fun heading(t: String) = TextView(act).apply {
        text = t.uppercase()
        textSize = 12f
        letterSpacing = 0.14f
        setTextColor(look.accent)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(act.dp(22f).toInt(), act.dp(12f).toInt(), 0, act.dp(2f).toInt())
    }

    // One widget at its real size on a piece of the background, its name under it.
    private fun preview(label: CharSequence, w: Int, h: Int, item: JSONObject, info: AppWidgetProviderInfo?, fill: (FrameLayout) -> Unit): View {
        val c = act
        val pw = (cellW * w).toInt()
        val ph = cellH * h
        val box = FrameLayout(c).apply {
            background = WallDrawable(wall, c.resources.displayMetrics.widthPixels, c.resources.displayMetrics.heightPixels, c.dp(22f), look.paper)
            clipToOutline = true
        }
        val holder = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(10f).toInt(), c.dp(8f).toInt(), c.dp(10f).toInt(), c.dp(4f).toInt())
            addView(box, LinearLayout.LayoutParams(pw, ph))
            addView(TextView(c).apply { text = label; textSize = 13f; setTextColor(look.soft); setPadding(c.dp(4f).toInt(), c.dp(6f).toInt(), 0, 0); maxLines = 1; maxWidth = pw })
        }
        loaders += box to { fill(box) }
        // Touch: tap adds, hold then drag places it.
        val press = HoldDrag(box,
            tap = { add(item, info) },
            hold = {},
            lift = { x, y -> lift(item, info, box, x, y) },
            move = move, drop = drop, cancel = cancel)
        box.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) { press.down(e); true } else press.touch(e) }
        return holder
    }

    private fun previewOf(info: AppWidgetProviderInfo, box: FrameLayout) {
        val c = act
        val m = c.dp(6f).toInt()
        val layout = if (Build.VERSION.SDK_INT >= 31 && info.previewLayout != 0) runCatching {
            android.widget.RemoteViews(info.provider.packageName, info.previewLayout).apply(c.applicationContext, box)
        }.getOrNull() else null
        if (layout != null) { box.addView(layout, FrameLayout.LayoutParams(-1, -1).apply { setMargins(m, m, m, m) }); return }
        val image = runCatching { info.loadPreviewImage(c, 0) }.getOrNull() ?: runCatching { info.loadIcon(c, 0) }.getOrNull()
        // At the top of its space, right under the app's name, not floating in the middle.
        box.addView(ImageView(c).apply { setImageDrawable(image); scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = true; box.layoutParams?.height?.takeIf { it > 0 }?.let { maxHeight = it - 2 * m } }, FrameLayout.LayoutParams(-1, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { setMargins(m, m, m, m) })
    }

    // Fills previews within a screen of the visible part.
    private fun loadVisible() {
        if (!::scroll.isInitialized) return
        val r = Rect()
        val it = loaders.iterator()
        while (it.hasNext()) {
            val (v, load) = it.next()
            if (!v.isAttachedToWindow) continue
            val loc = IntArray(2).also { a -> v.getLocationOnScreen(a) }
            val screenH = act.resources.displayMetrics.heightPixels
            val screenW = act.resources.displayMetrics.widthPixels
            if (loc[1] < screenH * 2 && loc[1] + v.height > -screenH && loc[0] < screenW * 2) { load(); it.remove() }
        }
        r.setEmpty()
    }
}
