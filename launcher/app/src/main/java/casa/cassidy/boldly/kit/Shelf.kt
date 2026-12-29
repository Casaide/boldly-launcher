package casa.cassidy.boldly.kit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextUtils
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import casa.cassidy.boldly.Look
import casa.cassidy.boldly.Pictures
import casa.cassidy.boldly.Wash
import casa.cassidy.boldly.WidgetRender
import casa.cassidy.boldly.dp
import org.json.JSONArray
import org.json.JSONObject

// Two parts for things with pictures (films, series, albums):
//
//   Shelf   a row you swipe sideways, or a grid with "columns", of one part
//           made for each item of a list: {"component": "Shelf",
//           "children": {"path": "/v/films", "componentId": "film"}, "columns": 3}
//   Poster  an item's picture with its name and a line under it:
//           {"component": "Poster", "image": "{poster}", "title": "{title}",
//            "line": "{label}", "progress": {"path": "progress"}, "shape": "poster" | "wide",
//            "action": {...}}
//
// Pictures are named, never linked ("jf:<id>:Primary:<tag>"): Pictures
// fetches them, only once they come into view.
internal object Shelf {
    fun shelf(context: Context, p: JSONObject, m: WidgetRender.Made): View {
        val c = p.optJSONObject("children") ?: JSONObject()
        val path = JSONObject().put("path", c.optString("path"))
        val cols = p.optInt("columns", 0)
        val gap = context.dp(p.optInt("gap", 12).toFloat()).toInt()
        val max = c.optInt("max", if (cols > 0) 300 else 40)
        val holder = LinearLayout(context).apply { orientation = if (cols > 0) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL }
        var had = ""
        m.on {
            val items = m.value(path) as? JSONArray ?: JSONArray()
            val key = items.toString()
            if (key == had) return@on
            had = key
            holder.removeAllViews()
            val n = minOf(items.length(), max)
            if (cols > 0) {
                var row: LinearLayout? = null
                for (i in 0 until n) {
                    if (i % cols == 0) row = LinearLayout(context).also { holder.addView(it, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = gap }) }
                    val v = m.each(c.optString("componentId"), items.get(i)) ?: View(context)
                    row!!.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i % cols > 0) marginStart = gap })
                }
                // Keep the last row's cards the same width as the others.
                if (n % cols != 0) repeat(cols - n % cols) { row?.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f).apply { marginStart = gap }) }
            } else for (i in 0 until n) {
                val v = m.each(c.optString("componentId"), items.get(i)) ?: continue
                holder.addView(v, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = gap })
            }
        }
        if (cols > 0) return holder
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false; clipToPadding = false; overScrollMode = View.OVER_SCROLL_NEVER
            addView(holder)
        }
    }

    fun poster(context: Context, look: Look, strands: IntArray, p: JSONObject, m: WidgetRender.Made, inGrid: Boolean): View {
        val wide = p.optString("shape") == "wide"
        val l = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val pic = Picture(context, look, strands, wide)
        val w = context.dp(if (wide) 236f else 116f).toInt()
        l.addView(pic, LinearLayout.LayoutParams(if (inGrid) -1 else w, -2))
        val title = TextView(context).apply {
            textSize = 14f; setTextColor(look.ink); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setPadding(context.dp(2f).toInt(), context.dp(7f).toInt(), 0, 0)
        }
        val line = TextView(context).apply { textSize = 12f; setTextColor(look.soft); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(context.dp(2f).toInt(), 0, 0, 0) }
        if (p.has("title")) l.addView(title, LinearLayout.LayoutParams(if (inGrid) -1 else w, -2))
        if (p.has("line")) l.addView(line, LinearLayout.LayoutParams(if (inGrid) -1 else w, -2))
        m.on {
            pic.show(m.value(p.opt("image"))?.toString().orEmpty(), (m.value(p.opt("progress")) as? Number)?.toFloat() ?: 0f)
            title.text = m.value(p.opt("title"))?.toString().orEmpty()
            line.text = m.value(p.opt("line"))?.toString().orEmpty()
            l.contentDescription = title.text.toString() + ", " + line.text
        }
        m.click(p.optJSONObject("action"))?.let { f -> l.setOnClickListener { f() } }
        return l
    }

    // The picture: rounded, filling its frame, with how far it was watched along the bottom.
    private class Picture(context: Context, private val look: Look, private val strands: IntArray, private val wide: Boolean) : View(context) {
        private var ref = ""
        private var at = 0f
        private var bmp: Bitmap? = null
        private var asked = ""
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Wash.alpha(look.ink, if (look.dark) 0.20f else 0.07f) }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        private val seen = Rect()
        private val radius = context.dp(14f)

        init {
            outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, radius) }
            clipToOutline = true
        }

        fun show(ref: String, at: Float) {
            this.at = at
            if (ref != this.ref) { this.ref = ref; bmp = Pictures.cached(ref, want()); asked = "" ; maybe() }
            invalidate()
        }

        private fun want() = if (width > 0) width else context.dp(if (wide) 236f else 116f).toInt()

        // Fetch once it's on screen; a long grid doesn't ask for every picture at once.
        private val look_ = ViewTreeObserver.OnScrollChangedListener { maybe() }
        private fun maybe() {
            if (ref.isEmpty() || bmp != null || asked == ref || !isAttachedToWindow || !getGlobalVisibleRect(seen)) return
            asked = ref
            val mine = ref
            Pictures.load(context, ref, want()) { b -> if (mine == ref) { bmp = b; invalidate() } }
        }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); viewTreeObserver.addOnScrollChangedListener(look_); post { maybe() } }
        override fun onDetachedFromWindow() { super.onDetachedFromWindow(); viewTreeObserver.removeOnScrollChangedListener(look_) }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); if (changed) post { maybe() } }

        override fun onMeasure(w: Int, h: Int) {
            val width = MeasureSpec.getSize(w)
            setMeasuredDimension(width, if (wide) width * 9 / 16 else width * 3 / 2)
        }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val b = bmp
            if (b == null) c.drawRect(0f, 0f, w, h, dim)
            else {
                val s = maxOf(w / b.width, h / b.height)
                val dw = b.width * s; val dh = b.height * s
                r.set((w - dw) / 2, (h - dh) / 2, (w + dw) / 2, (h + dh) / 2)
                c.drawBitmap(b, null, r, paint)
            }
            if (at > 0f) {
                val lh = context.dp(4f)
                c.drawRect(0f, h - lh, w, h, track)
                if (fill.shader == null) fill.shader = LinearGradient(0f, 0f, w, 0f, strands, null, Shader.TileMode.CLAMP)
                c.drawRect(0f, h - lh, w * at.coerceIn(0.03f, 1f), h, fill)
            }
        }
    }
}
