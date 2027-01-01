package casa.cassidy.boldly

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

// Apps that newly offer things Boldly can do: one small card above the dock,
// in Boldly's card style. Tapping it or Look shows what they offer (nothing
// is on until the person says so); Not now or a swipe puts it away, and it
// isn't shown again. Several apps make one card.
class OfferCard(private val act: HomeActivity) {
    private var shown: View? = null
    val showing get() = shown != null

    fun show(offers: List<Offers.Offer>, look: Look, bottom: Int) {
        if (offers.isEmpty()) return
        close()
        val one = offers.singleOrNull()
        fun px(v: Float) = act.dp(v).toInt()
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = act.dp(22f); setColor(look.glass) }
            elevation = act.dp(6f)
            setPadding(px(16f), px(14f), px(10f), px(6f))
        }
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        // Up to three app icons, overlapping a little.
        val faces = FrameLayout(act)
        offers.mapNotNull { act.store.resolve(it.pkg) }.distinctBy { it.pkg }.take(3).forEachIndexed { i, a ->
            act.icons[a]?.let { b -> faces.addView(ImageView(act).apply { setImageBitmap(b) }, FrameLayout.LayoutParams(px(40f), px(40f)).apply { marginStart = px(22f) * i }) }
        }
        if (faces.childCount > 0) row.addView(faces, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(12f) })
        val words = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        words.addView(TextView(act).apply {
            text = if (one != null) "${one.label} works with Boldly" else "${offers.size} apps work with Boldly"
            textSize = 16f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        words.addView(TextView(act).apply {
            text = if (one != null) said(one) else "See what each can add to What Boldly can do"
            textSize = 14f; setTextColor(look.soft); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(row)
        val buttons = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        buttons.addView(button("Not now", look.soft, look) { close() })
        buttons.addView(button("Look", look.accent, look, strong = true) { close(); look(one) })
        card.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4f) })
        card.setOnClickListener { close(); look(one) }
        val holder = SwipeAway(act) { close() }.apply { addView(card) }
        act.stage.addView(holder, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { leftMargin = px(16f); rightMargin = px(16f); bottomMargin = bottom })
        holder.alpha = 0f; holder.translationY = act.dp(12f)
        holder.animate().alpha(1f).translationY(0f).setDuration(220).start()
        shown = holder
    }

    // What one app adds, in plain words: its first few verbs' titles.
    private fun said(o: Offers.Offer): String {
        val titles = o.verbs.keys().asSequence().mapNotNull { o.verbs.optJSONObject(it)?.optString("title")?.takeIf { t -> t.isNotEmpty() } }.toList()
        val n = titles.size
        val few = titles.take(2).joinToString(", ") { it.lowercase() }
        return when {
            n == 0 -> "It can add to what Boldly can do"
            n == 1 -> "It can add: $few"
            n <= 2 -> "It can add $n things: $few"
            else -> "It can add $n things, like $few"
        }
    }

    private fun look(one: Offers.Offer?) = if (one != null) act.abilities.approve(one) else act.abilities.open()

    private fun button(label: String, colour: Int, look: Look, strong: Boolean = false, tap: () -> Unit) = TextView(act).apply {
        text = label; textSize = 15f; gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (strong) android.graphics.Color.WHITE else colour)
        val h = act.dp(16f).toInt(); val v = act.dp(9f).toInt()
        setPadding(h, v, h, v); minHeight = act.dp(44f).toInt()
        if (strong) background = GradientDrawable().apply { cornerRadius = act.dp(20f); setColor(look.accent) }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(6f).toInt(); topMargin = act.dp(4f).toInt(); bottomMargin = act.dp(8f).toInt() }
        setOnClickListener { tap() }
    }

    fun close() {
        val v = shown ?: return
        shown = null
        v.animate().alpha(0f).setDuration(160).withEndAction { (v.parent as? android.view.ViewGroup)?.removeView(v) }.start()
    }
}
