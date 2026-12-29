package casa.cassidy.boldly

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

// Videos: every video on the phone in one calm list, newest first, under
// plain headings (Today, This week, December), with a folder row to narrow
// it and the one you were watching on top. Tap plays it full screen.
// A framework ListView, so only the rows on screen exist and thumbnails
// load as they come into view.
class VideosActivity : Activity() {
    private lateinit var look: Look
    private lateinit var strands: IntArray
    private lateinit var videos: Videos
    private val list by lazy { ListView(this) }
    private var all: List<Video> = emptyList()
    private var folder = ""
    private var rows: List<Row> = emptyList()
    private lateinit var header: LinearLayout
    private val pad by lazy { dp(20f).toInt() }

    private sealed class Row {
        class Heading(val text: String) : Row()
        class Pair(val a: Video, val b: Video?) : Row()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = 0; window.navigationBarColor = 0
        videos = Videos(this)
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val setup = Folder(this).read(night)
        look = setup.look
        strands = Wash.colours(setup)
        folder = intent.getStringExtra("folder").orEmpty()
        val stage = FrameLayout(this)
        stage.post {
            val art = runCatching { assets.open("${setup.background}.jpg").use(BitmapFactory::decodeStream) }.getOrNull()
            stage.background = BitmapDrawable(resources, Wash.sheet(this, stage.width.coerceAtLeast(1), stage.height.coerceAtLeast(1), look, strands, art))
        }
        header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        list.apply {
            divider = null; dividerHeight = 0; selector = GradientDrawable(); isVerticalScrollBarEnabled = false
            clipToPadding = false; cacheColorHint = 0; overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addHeaderView(header, null, false)
            adapter = Adapter()
        }
        stage.addView(list, FrameLayout.LayoutParams(-1, -1))
        stage.setOnApplyWindowInsetsListener { _, ins ->
            val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars())
            list.setPadding(pad, bars.top + dp(8f).toInt(), pad, bars.bottom + dp(24f).toInt()); ins
        }
        setContentView(stage)
        if (!videos.allowed()) { asked++; requestPermissions(arrayOf(videos.permission), 1) }
    }

    private var asked = 0

    override fun onResume() { super.onResume(); refresh() }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) = refresh()

    private fun refresh() {
        Thread {
            val got = runCatching { videos.all() }.getOrDefault(emptyList())
            runOnUiThread { all = got; if (folder.isNotEmpty() && all.none { it.folder == folder }) folder = ""; build() }
        }.start()
    }

    // ---- The top: title, folders, carry on -------------------------------------

    private fun build() {
        header.removeAllViews()
        val shown = if (folder.isEmpty()) all else all.filter { it.folder == folder }
        header.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "‹"; textSize = 30f; setTextColor(look.ink); setPadding(0, 0, dp(14f).toInt(), dp(4f).toInt())
                contentDescription = "Back"; setOnClickListener { finish() }
            })
            addView(TextView(context).apply {
                text = "Videos"; textSize = 30f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        if (!videos.allowed()) { header.addView(ask()); rows = emptyList(); changed(); return }
        header.addView(text(when (shown.size) { 0 -> "No videos here yet"; 1 -> "1 video"; else -> "${shown.size} videos" } +
            (if (shown.isNotEmpty()) " · " + hours(shown.sumOf { it.ms }) else ""), 13f, look.soft),
            LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(30f).toInt() })
        val folders = all.groupBy { it.folder }.entries.sortedByDescending { it.value.size }
        if (folders.size > 1) header.addView(chips(folders.map { it.key to it.value.size }), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16f).toInt() })
        videos.carryOn(shown).firstOrNull()?.let { v ->
            header.addView(carryOn(v), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18f).toInt() })
        }
        val out = ArrayList<Row>()
        shown.groupBy { Videos.section(it.added) }.forEach { (head, vs) ->
            out.add(Row.Heading(head))
            vs.chunked(2).forEach { out.add(Row.Pair(it[0], it.getOrNull(1))) }
        }
        rows = out
        changed()
    }

    private fun changed() = ((list.adapter as android.widget.HeaderViewListAdapter).wrappedAdapter as BaseAdapter).notifyDataSetChanged()

    private fun hours(ms: Long): String {
        val m = ms / 60_000
        return if (m < 1) "under a minute" else if (m < 60) "$m min to watch" else "${m / 60} h ${m % 60} min to watch"
    }

    private fun ask() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val c = dp(18f).toInt(); setPadding(c, c, c, c)
        background = GradientDrawable().apply { cornerRadius = dp(22f); setColor(look.glass) }
        addView(text("See your videos here", 17f, look.ink, medium = true))
        addView(text("Boldly needs your OK once to show the videos on this phone. They stay on the phone.", 14f, look.soft).apply { setPadding(0, dp(6f).toInt(), 0, dp(12f).toInt()) })
        addView(pill("Allow", filled = true) {
            // Asked and refused twice, Android stops asking: its settings page is the way then.
            if (asked >= 2 && !shouldShowRequestPermissionRationale(videos.permission))
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)))
            else { asked++; requestPermissions(arrayOf(videos.permission), 1) }
        }, LinearLayout.LayoutParams(-2, -2))
    }.also { it.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18f).toInt() } }

    private fun chips(fs: List<kotlin.Pair<String, Int>>): View {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        fun chip(label: String, key: String) = pill(label, filled = folder == key) {
            if (folder != key) { folder = key; haptic(); build(); list.setSelection(0) }
        }
        row.addView(chip("All", ""))
        fs.forEach { (name, _) -> row.addView(chip(name, name), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8f).toInt() }) }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; clipToPadding = false; overScrollMode = View.OVER_SCROLL_NEVER
            addView(row)
        }
    }

    // The one you were watching: wide picture, name, how long is left, a line for how far.
    private fun carryOn(v: Video): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, strands).apply { cornerRadius = dp(24f) }
            val c = dp(14f).toInt(); setPadding(c, c, c, c)
            setOnClickListener { play(v) }
        }
        card.addView(text("Carry on watching", 12f, 0xF2FFFFFF.toInt(), medium = true).apply { isAllCaps = true; letterSpacing = 0.12f })
        val pic = Picture(v, big = true).apply { showLength = false }
        card.addView(pic, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f).toInt() })
        card.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(v.name, 16f, Color.WHITE, medium = true))
                addView(text(Videos.minutesLeft(v.ms - videos.left(v)), 13f, 0xE6FFFFFF.toInt()))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.g_play); imageTintList = android.content.res.ColorStateList.valueOf(strands.first())
                val q = dp(12f).toInt(); setPadding(q, q, q, q); contentDescription = "Play"
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            }, LinearLayout.LayoutParams(dp(48f).toInt(), dp(48f).toInt()))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f).toInt() })
        return card
    }

    private fun play(v: Video) { haptic(); PlayerActivity.play(this, v.id, folder) }

    // ---- The list ----------------------------------------------------------------

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (rows[i] is Row.Heading) 0 else 1
        override fun isEnabled(i: Int) = false

        override fun getView(i: Int, old: View?, parent: ViewGroup): View = when (val r = rows[i]) {
            is Row.Heading -> ((old as? TextView) ?: text("", 15f, look.ink, medium = true).apply {
                setPadding(dp(4f).toInt(), dp(26f).toInt(), 0, dp(10f).toInt())
            }).apply { text = r.text }
            is Row.Pair -> {
                val row = (old as? PairRow) ?: PairRow()
                row.set(r.a, r.b); row
            }
        }
    }

    private inner class PairRow : LinearLayout(this@VideosActivity) {
        val left = Tile(); val right = Tile()
        init {
            setPadding(0, 0, 0, dp(14f).toInt())
            addView(left, LayoutParams(0, -2, 1f))
            addView(right, LayoutParams(0, -2, 1f).apply { leftMargin = dp(12f).toInt() })
        }
        fun set(a: Video, b: Video?) {
            left.set(a)
            if (b == null) right.visibility = View.INVISIBLE else { right.visibility = View.VISIBLE; right.set(b) }
        }
    }

    // One video: its picture with the length on it, a line for how far you got, the name and day.
    private inner class Tile : LinearLayout(this@VideosActivity) {
        val pic = Picture(null, big = false)
        val name = text("", 14f, look.ink, medium = true).apply { maxLines = 1 }
        val day = text("", 12f, look.soft).apply { maxLines = 1 }
        init {
            orientation = VERTICAL
            addView(pic, LayoutParams(-1, -2))
            addView(name, LayoutParams(-1, -2).apply { topMargin = dp(8f).toInt(); leftMargin = dp(2f).toInt() })
            addView(day, LayoutParams(-1, -2).apply { leftMargin = dp(2f).toInt() })
        }
        fun set(v: Video) {
            pic.show(v)
            name.text = v.name
            day.text = Videos.day(v.added) + if (folder.isEmpty()) " · ${v.folder}" else ""
            setOnClickListener { play(v) }
            contentDescription = "${v.name}, ${Videos.clock(v.ms)}"
        }
    }

    // A video's still, 16:9 with rounded corners, the length in a pill,
    // and how far it was watched as a thin strands line along the bottom.
    private inner class Picture(v: Video?, big: Boolean) : View(this@VideosActivity) {
        private var video: Video? = null
        private var bmp: android.graphics.Bitmap? = null
        var showLength = true
        private val radius = dp(if (big) 16f else 14f)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Wash.alpha(look.ink, if (look.dark) 0.22f else 0.08f) }
        private val tag = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
        private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = dp(11.5f); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()

        init {
            outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, radius) }
            clipToOutline = true
            v?.let(::show)
        }

        fun show(v: Video) {
            if (video?.id == v.id && bmp != null) { invalidate(); return }
            video = v; bmp = Thumbs.cached(v.id)
            if (bmp == null) Thumbs.load(context, v, if (width > 0) width else resources.displayMetrics.widthPixels / 2) { b -> if (video?.id == v.id) { bmp = b; invalidate() } }
            invalidate()
        }

        override fun onMeasure(w: Int, h: Int) { val width = MeasureSpec.getSize(w); setMeasuredDimension(width, width * 9 / 16) }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val b = bmp
            if (b == null) c.drawRect(0f, 0f, w, h, dim)
            else {
                // Fill the frame, cropping the middle: upright videos show their centre.
                val s = maxOf(w / b.width, h / b.height)
                val dw = b.width * s; val dh = b.height * s
                r.set((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2)
                c.drawBitmap(b, null, r, paint)
            }
            val v = video ?: return
            if (showLength && v.ms > 0) {
                val t = Videos.clock(v.ms); val tw = words.measureText(t); val p = dp(6f); val m = dp(7f)
                r.set(w - tw - 2 * p - m, h - dp(20f) - m, w - m, h - m)
                c.drawRoundRect(r, dp(10f), dp(10f), tag)
                c.drawText(t, r.left + p, r.bottom - dp(5.5f), words)
            }
            val seen = videos.left(v)
            if (seen > 0 && v.ms > 0) {
                val lh = dp(3.5f)
                c.drawRect(0f, h - lh, w, h, track)
                fill.shader = android.graphics.LinearGradient(0f, 0f, w, 0f, strands, null, android.graphics.Shader.TileMode.CLAMP)
                c.drawRect(0f, h - lh, w * (seen.toFloat() / v.ms).coerceIn(0.02f, 1f), h, fill)
            }
        }
    }

    // ---- Small parts ---------------------------------------------------------------

    private fun text(t: String, size: Float, colour: Int, medium: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(colour); ellipsize = TextUtils.TruncateAt.END; maxLines = 2
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun pill(label: String, filled: Boolean, tap: () -> Unit) = TextView(this).apply {
        text = label; textSize = 14f; gravity = Gravity.CENTER; maxLines = 1
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val h = dp(16f).toInt(); setPadding(h, dp(9f).toInt(), h, dp(9f).toInt())
        setTextColor(if (filled) look.paper else look.ink)
        background = GradientDrawable().apply {
            cornerRadius = dp(20f)
            setColor(if (filled) look.accent else look.glass)
            if (!filled) setStroke(dp(1f).toInt(), Wash.alpha(look.ink, 0.08f))
        }
        setOnClickListener { tap() }
    }

    private fun haptic() = window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)

    companion object {
        fun open(context: android.content.Context) = context.startActivity(Intent(context, VideosActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
