package casa.cassidy.boldly

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import casa.cassidy.boldly.kit.Notices
import org.json.JSONObject

// The card on home after one of yours started by itself and did something:
// what it did and why, with Not today, Turn off and Change it. It stays
// until you answer or close it. One at a time; a newer one takes its place.
class RanCard(private val act: HomeActivity) {
    private val look get() = act.setup.look
    private fun px(v: Float) = act.dp(v).toInt()

    fun show(n: JSONObject, name: String) {
        shown?.let { act.stage.removeView(it) }
        val id = n.optString("id")
        val stopped = !Starts.on(act, name)
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14f), px(14f), px(8f), px(6f))
            background = GradientDrawable().apply { cornerRadius = act.dp(24f); setColor(if (look.dark) look.card else 0xFFFFFFFF.toInt()) }
            elevation = act.dp(10f); isClickable = true
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                val r = act.engine.routine(name)
                addView(ImageView(act).apply {
                    setImageDrawable(act.getDrawable(Glyphs.of(r?.let(act.engine::glyphOf) ?: "routine"))?.mutate()?.apply { setTint(0xFFFFFFFF.toInt()) })
                    background = GradientDrawable(GradientDrawable.Orientation.BL_TR, Wash.colours(act.setup)).apply { cornerRadius = act.dp(12f) }
                    val p = px(9f); setPadding(p, p, p, p)
                }, LinearLayout.LayoutParams(px(40f), px(40f)))
                addView(LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(px(12f), 0, px(4f), 0)
                    addView(text(n.optString("title"), 16f, look.ink, true))
                    addView(text(n.optString("text"), 14f, look.soft).apply { setPadding(0, px(2f), 0, 0); setLineSpacing(0f, 1.1f) })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(ImageView(act).apply {
                    setImageDrawable(act.getDrawable(R.drawable.g_remove)?.mutate()?.apply { setTint(look.soft) })
                    contentDescription = "Close"
                    val p = px(10f); setPadding(p, p, p, p)
                    setOnClickListener { close(id) }
                }, LinearLayout.LayoutParams(px(40f), px(40f)))
            })
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(px(48f), px(4f), 0, 0)
                if (stopped) action("Turn on again") { Starts.setOn(act, name, true); close(id); act.notice("It starts by itself again", null) }
                else {
                    action("Not today") { Starts.notToday(act, name); close(id); act.notice("Off until tomorrow", null) }
                    action("Turn off") { Starts.setOn(act, name, false); close(id); act.notice("It won't start by itself", "Undo" to { Starts.setOn(act, name, true) }) }
                }
                action("Change it", soft = true) { close(id); act.editRoutine(name) }
            })
        }
        val bottom = act.aboveDock()
        act.stage.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = bottom; leftMargin = px(12f); rightMargin = px(12f) })
        card.alpha = 0f; card.translationY = act.dp(16f)
        card.animate().alpha(1f).translationY(0f).setDuration(220).start()
        shown = card
    }

    private fun LinearLayout.action(t: String, soft: Boolean = false, run: () -> Unit) {
        addView(text(t, 14f, if (soft) look.soft else look.accent, true).apply {
            setPadding(px(8f), px(10f), px(10f), px(10f))
            setOnClickListener { run() }
        })
    }

    private fun close(id: String) {
        val v = shown ?: return
        shown = null
        Notices.clear(act, id)
        v.animate().alpha(0f).setDuration(160).withEndAction { act.stage.removeView(v) }.start()
    }

    private fun text(t: String, size: Float, colour: Int, medium: Boolean = false) = TextView(act).apply {
        text = t; textSize = size; setTextColor(colour)
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    companion object {
        private var shown: View? = null
    }
}
