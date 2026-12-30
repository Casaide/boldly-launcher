package casa.cassidy.boldly

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView

class MenuItem(val label: String, val icon: Drawable? = null, val sub: String? = null, val run: () -> Unit)

class Segments(val names: List<String>, val chosen: Int, val pick: (Int) -> Unit)

// What a hold menu is made of, top to bottom.
sealed class Part {
    // Big round tiles in a row: apps, Open a file.
    class Tiles(val items: List<MenuItem>) : Part()
    class Heading(val text: String) : Part()
    class Row(val item: MenuItem, val segments: Segments? = null) : Part()
    object Line : Part()
    // Small icon buttons in a row: To dock, App info, Remove.
    class Buttons(val items: List<MenuItem>) : Part()
    // Text pills that scroll sideways (testing tools).
    class Chips(val items: List<MenuItem>) : Part()
    // Two text links at the bottom: Share my setup, Edit this menu.
    class Footer(val left: MenuItem, val right: MenuItem) : Part()
    // A row that opens a list under itself, in the menu (your saved codes).
    // load is called off the main thread and hands back the list's rows.
    class Expand(val item: MenuItem, val load: () -> List<MenuItem>) : Part()
    // A group: a row with › that opens its own parts in place of the menu,
    // with a way back at the top.
    class Sub(val item: MenuItem, val open: () -> List<Part>) : Part()
}

// The way back from a group, at its top.
private class Back(val title: String) : Part()

// The hold menu: a card as wide as the screen allows, under the finger on
// home, above the app that was held.
class HoldMenu(private val context: Context, var look: Look) {
    var strands = Wash.STRANDS
    private var open: PopupWindow? = null

    fun dismiss() { open?.dismiss(); open = null }
    val showing get() = open?.isShowing == true

    // The plain kind: a title and rows (widgets use it).
    fun show(root: View, near: Rect, title: String?, items: List<MenuItem>) =
        show(root, near, listOfNotNull(title?.let { Part.Heading(it.uppercase()) }) + items.map { Part.Row(it) }, under = false)

    fun show(root: View, near: Rect, parts: List<Part>, under: Boolean) {
        dismiss()
        val pad = context.dp(12f).toInt()
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, context.dp(14f).toInt(), pad, context.dp(10f).toInt())
        }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            background = Wash.panel(context, look, strands, context.dp(26f))
            elevation = context.dp(12f)
            clipToOutline = true
            addView(box)
        }
        val popup = PopupWindow(scroll, 0, 0, true)
        val close: (MenuItem) -> View.OnClickListener = { item -> View.OnClickListener { popup.dismiss(); item.run() } }
        // Where the menu sits, once shown: a list opening grows it downwards
        // only, so nothing already in it moves.
        var at = Rect()
        val side = context.dp(24f).toInt()
        val w = minOf(root.width - side * 2, context.dp(420f).toInt())
        val top = context.dp(40f).toInt()
        fun grow() {
            if (!popup.isShowing) return
            box.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
            val h = minOf(box.measuredHeight, root.height - top - at.top)
            at = Rect(at.left, at.top, at.right, at.top + h)
            popup.update(at.left, at.top, w, h)
        }
        lateinit var fill: (List<Part>) -> Unit
        var current = parts
        val trail = ArrayList<List<Part>>()
        fun add(part: Part) {
            when (part) {
                is Part.Tiles -> box.addView(tiles(part.items, close), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = context.dp(4f).toInt() })
                is Part.Heading -> box.addView(TextView(context).apply {
                    text = part.text
                    textSize = 11f
                    letterSpacing = 0.14f
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setTextColor(look.soft)
                    setPadding(context.dp(8f).toInt(), context.dp(if (box.childCount == 0) 0f else 10f).toInt(), 0, context.dp(4f).toInt())
                })
                is Part.Row -> box.addView(row(part.item, part.segments, popup, close))
                Part.Line -> box.addView(View(context).apply { setBackgroundColor(Wash.alpha(look.ink, if (look.dark) 0.12f else 0.08f)) },
                    LinearLayout.LayoutParams(-1, context.dp(1f).toInt()).apply { val m = context.dp(8f).toInt(); setMargins(m, context.dp(6f).toInt(), m, context.dp(6f).toInt()) })
                is Part.Buttons -> box.addView(buttons(part.items, close))
                is Part.Chips -> box.addView(chips(part.items, close))
                is Part.Expand -> {
                    val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(context.dp(20f).toInt(), 0, 0, 0) }
                    val head = row(part.item, null, popup, close)
                    val arrow = TextView(context).apply { text = "›"; textSize = 22f; setTextColor(look.soft); setPadding(context.dp(8f).toInt(), 0, context.dp(6f).toInt(), context.dp(2f).toInt()) }
                    head.addView(arrow)
                    head.setOnClickListener {
                        if (list.visibility == View.VISIBLE) { list.visibility = View.GONE; arrow.rotation = 0f; grow(); return@setOnClickListener }
                        list.visibility = View.VISIBLE; arrow.rotation = 90f
                        list.removeAllViews()
                        list.addView(row(MenuItem("Looking…", null, null) {}, null, popup, close).apply { isClickable = false })
                        grow()
                        Thread {
                            val rows = runCatching(part.load).getOrElse { listOf(MenuItem("Couldn't read it", null, it.message) {}) }
                            list.post {
                                list.removeAllViews()
                                rows.forEach { r -> list.addView(row(r, null, popup, close)) }
                                grow()
                                // The opened list comes into view, the row that opened it at the top.
                                scroll.post { if (head.top + list.height > scroll.scrollY + scroll.height) scroll.smoothScrollTo(0, head.top) }
                            }
                        }.start()
                    }
                    box.addView(head); box.addView(list)
                }
                is Part.Sub -> {
                    val head = row(part.item, null, popup, close)
                    head.addView(TextView(context).apply { text = "›"; textSize = 22f; setTextColor(look.soft); setPadding(context.dp(8f).toInt(), 0, context.dp(6f).toInt(), context.dp(2f).toInt()) })
                    head.setOnClickListener { val now = current; trail.add(now); fill(listOf(Back(part.item.label)) + part.open()) }
                    box.addView(head)
                }
                is Back -> box.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = context.dp(48f).toInt()
                    setPadding(context.dp(6f).toInt(), 0, context.dp(6f).toInt(), 0)
                    background = press(context.dp(14f))
                    contentDescription = "Back"
                    addView(TextView(context).apply { text = "‹"; textSize = 26f; setTextColor(look.ink); gravity = Gravity.CENTER; setPadding(0, 0, 0, context.dp(3f).toInt()) },
                        LinearLayout.LayoutParams(context.dp(32f).toInt(), -2).apply { marginEnd = context.dp(12f).toInt() })
                    addView(TextView(context).apply { text = part.title; textSize = 17f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) })
                    setOnClickListener { fill(trail.removeAt(trail.size - 1)) }
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = context.dp(2f).toInt() })
                is Part.Footer -> box.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(context.dp(8f).toInt(), context.dp(8f).toInt(), context.dp(8f).toInt(), context.dp(2f).toInt())
                    addView(link(part.left, close), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(link(part.right, close).apply { gravity = Gravity.END }, LinearLayout.LayoutParams(0, -2, 1f))
                })
            }
        }
        // A group opens in place: the menu keeps its top, so nothing jumps
        // under the finger; only its height follows what's in it.
        fill = { list -> current = list; box.removeAllViews(); list.forEach(::add); scroll.scrollTo(0, 0); grow() }
        parts.forEach(::add)
        popup.setBackgroundDrawable(ColorDrawable(0))
        popup.elevation = context.dp(12f)
        popup.isClippingEnabled = true
        popup.animationStyle = android.R.style.Animation_Dialog
        box.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        val h = minOf(box.measuredHeight, root.height - top * 2)
        popup.width = w
        popup.height = h
        val x = (root.width - w) / 2
        val gap = context.dp(if (under) 40f else 12f).toInt()
        val below = near.bottom + gap
        val above = near.top - h - gap
        val y = when {
            under && below + h < root.height - top -> below
            !under && above > top -> above
            under -> maxOf(top, above)
            else -> minOf(below, root.height - h - top)
        }
        popup.showAtLocation(root, Gravity.NO_GRAVITY, x, y)
        at = Rect(x, y, x + w, y + h)
        open = popup
    }

    private fun press(radius: Float) = RippleDrawable(ColorStateList.valueOf(Wash.alpha(look.ink, 0.10f)), null,
        GradientDrawable().apply { cornerRadius = radius; setColor(0xFFFFFFFF.toInt()) })

    private fun tiles(items: List<MenuItem>, close: (MenuItem) -> View.OnClickListener) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        items.forEach { item ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, context.dp(4f).toInt(), 0, context.dp(6f).toInt())
                background = press(context.dp(18f))
                contentDescription = item.label
                val s = context.dp(52f).toInt()
                addView(ImageView(context).apply { setImageDrawable(item.icon); elevation = context.dp(3f); outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0) } }, LinearLayout.LayoutParams(s, s))
                addView(TextView(context).apply {
                    text = item.label; textSize = 13f; setTextColor(look.ink); maxLines = 1
                    // Added without layout params, a child of a vertical
                    // LinearLayout is as wide as its parent: centre the text.
                    gravity = Gravity.CENTER_HORIZONTAL
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setPadding(0, context.dp(7f).toInt(), 0, 0)
                })
                setOnClickListener(close(item))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun glyph(d: Drawable?, size: Float, tint: Boolean) = d?.mutate()?.also {
        val s = context.dp(size).toInt()
        it.setBounds(0, 0, s, s)
        if (tint) it.setTint(look.accent)
    }

    private fun row(item: MenuItem, seg: Segments?, popup: PopupWindow, close: (MenuItem) -> View.OnClickListener) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(48f).toInt()
        setPadding(context.dp(6f).toInt(), context.dp(2f).toInt(), context.dp(6f).toInt(), context.dp(2f).toInt())
        background = press(context.dp(14f))
        addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            item.icon?.let { setImageDrawable(it) } ?: run { visibility = View.GONE }
        }, LinearLayout.LayoutParams(context.dp(32f).toInt(), context.dp(32f).toInt()).apply { marginEnd = context.dp(12f).toInt() })
        addView(TextView(context).apply {
            val sub = item.sub
            text = if (sub == null) item.label else android.text.SpannableStringBuilder(item.label).apply {
                append("\n")
                val at = length
                append(sub)
                setSpan(android.text.style.AbsoluteSizeSpan(12, true), at, length, 0)
                setSpan(android.text.style.ForegroundColorSpan(look.soft), at, length, 0)
                setSpan(android.text.style.TypefaceSpan("sans-serif"), at, length, 0)
            }
            textSize = 15f
            setTextColor(look.ink)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setLineSpacing(context.dp(1f), 1f)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (seg != null) addView(segments(seg, popup))
        setOnClickListener(if (seg != null) View.OnClickListener { } else close(item))
    }

    private fun segments(seg: Segments, popup: PopupWindow) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        val p = context.dp(3f).toInt()
        setPadding(p, p, p, p)
        background = GradientDrawable().apply { cornerRadius = context.dp(16f); setColor(Wash.alpha(look.ink, if (look.dark) 0.10f else 0.06f)) }
        seg.names.forEachIndexed { i, n ->
            addView(TextView(context).apply {
                text = n
                textSize = 12f
                val on = i == seg.chosen
                typeface = Typeface.create("sans-serif-medium", if (on) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (on) look.ink else look.soft)
                setPadding(context.dp(10f).toInt(), context.dp(5f).toInt(), context.dp(10f).toInt(), context.dp(5f).toInt())
                if (on) { background = GradientDrawable().apply { cornerRadius = context.dp(13f); setColor(look.card) }; elevation = context.dp(1f) }
                setOnClickListener { popup.dismiss(); seg.pick(i) }
            })
        }
    }

    private fun buttons(items: List<MenuItem>, close: (MenuItem) -> View.OnClickListener) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, context.dp(2f).toInt(), 0, 0)
        items.forEach { item ->
            addView(TextView(context).apply {
                text = item.label
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(look.ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setCompoundDrawablesRelative(null, glyph(item.icon, 22f, true), null, null)
                compoundDrawablePadding = context.dp(4f).toInt()
                setPadding(0, context.dp(8f).toInt(), 0, context.dp(6f).toInt())
                background = press(context.dp(14f))
                setOnClickListener(close(item))
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun chips(items: List<MenuItem>, close: (MenuItem) -> View.OnClickListener) = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        // Chips that don't fit fade out at the edge instead of being cut.
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(context.dp(36f).toInt())
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(context.dp(4f).toInt(), context.dp(2f).toInt(), context.dp(4f).toInt(), context.dp(4f).toInt())
            items.forEach { item ->
                addView(TextView(context).apply {
                    text = item.label
                    textSize = 13f
                    setTextColor(look.ink)
                    setPadding(context.dp(12f).toInt(), context.dp(7f).toInt(), context.dp(12f).toInt(), context.dp(7f).toInt())
                    background = RippleDrawable(ColorStateList.valueOf(Wash.alpha(look.ink, 0.12f)),
                        GradientDrawable().apply { cornerRadius = context.dp(16f); setColor(Wash.alpha(look.ink, if (look.dark) 0.10f else 0.06f)) }, null)
                    setOnClickListener(close(item))
                }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = context.dp(6f).toInt() })
            }
        })
    }

    private fun link(item: MenuItem, close: (MenuItem) -> View.OnClickListener) = TextView(context).apply {
        text = item.label
        textSize = 13f
        setTextColor(look.accent)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setPadding(0, context.dp(6f).toInt(), 0, context.dp(6f).toInt())
        setOnClickListener(close(item))
    }

    // A glyph tinted in the accent, for a row.
    fun mark(res: Int): Drawable = context.getDrawable(res)!!.mutate().apply { setTint(look.accent) }

    // A glyph inside a circle in the accent's colours, like an app icon.
    fun ring(res: Int): Drawable = Ring(context, look, context.getDrawable(res)!!.mutate())

    // A letter in a ring of its own colour, like a Tile's mark: a saved card.
    fun letter(mark: String, hue: Int): Drawable = Letter(context, look, mark.take(2), hue)

    // A recent file: its app's icon, small.
    fun small(bmp: android.graphics.Bitmap?) = bmp?.let { android.graphics.drawable.BitmapDrawable(context.resources, it) }
}

private class Ring(context: Context, private val look: Look, private val glyph: Drawable) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (look.dark) Wash.blend(0xFF1C2547.toInt(), look.accent, 0.2f) else Wash.blend(0xFFFFFFFF.toInt(), look.accent, 0.11f) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(2f); color = look.accent }

    init { glyph.setTint(look.accent) }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val r = b.width() / 2f
        canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), r - edge.strokeWidth / 2, fill)
        canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), r - edge.strokeWidth / 2, edge)
        val g = (b.width() * 0.56f).toInt()
        val l = b.left + (b.width() - g) / 2
        val t = b.top + (b.height() - g) / 2
        glyph.setBounds(l, t, l + g, t + g)
        glyph.draw(canvas)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Drawable") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

private class Letter(context: Context, look: Look, private val mark: String, hue: Int) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Wash.alpha(hue, if (look.dark) 0.22f else 0.12f) }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dp(2f); color = hue }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hue; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val r = b.width() / 2f - edge.strokeWidth / 2
        canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), r, fill)
        canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), r, edge)
        text.textSize = b.width() * 0.42f
        canvas.drawText(mark, b.exactCenterX(), b.exactCenterY() - (text.descent() + text.ascent()) / 2, text)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Drawable") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
