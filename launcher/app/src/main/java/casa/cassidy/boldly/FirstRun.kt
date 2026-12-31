package casa.cassidy.boldly

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

// One quick choice on first start: who should help. Over the strands, in
// thumb reach: one card per agent in agents.json (Get for those not on the
// phone), Continue with the picked one, Skip for now. The choice goes into
// agents.json, which is also where to change the list.
class FirstRun(private val act: HomeActivity) {
    private val agents = Agents(act)
    private val look get() = act.setup.look
    private var shown: View? = null
    // Left for a store from this screen (Get): it comes back on return, so the
    // agent just installed can be picked.
    private var away = false
    private fun px(v: Float) = act.dp(v).toInt()

    fun maybe() { if (!agents.asked) show() }

    fun show() {
        shown?.let { act.stage.removeView(it) }
        val list = agents.all()
        if (list.isEmpty()) return
        // The default if it's on the phone, else the first that is; none on the phone: none picked.
        var picked = (agents.default()?.takeIf(agents::installed) ?: list.firstOrNull(agents::installed))?.id
        val none = list.none(agents::installed)
        val colours = Wash.colours(act.setup)
        val root = FrameLayout(act).apply {
            isClickable = true
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Wash.alpha(look.paper, 0.1f), Wash.alpha(look.paper, 0.86f), look.paper))
        }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(px(24f), 0, px(24f), px(28f)) }
        col.addView(text("ONE QUICK CHOICE", 12f, colours[0], true).apply { letterSpacing = 0.16f })
        col.addView(text("Who should help you?", 30f, look.ink, true).apply { setPadding(0, px(6f), 0, px(4f)) })
        col.addView(text(if (none) "An AI app can help you change your home. You don't have one yet: get one, or carry on without. You can add one any time." else "An AI app can help you change your home. Pick the one you use, or carry on without. You can change it any time.", 15f, look.soft).apply { setPadding(0, 0, 0, px(18f)) })
        val cards = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val go = text("", 17f, 0xFFFFFFFF.toInt(), true).apply {
            gravity = Gravity.CENTER; setPadding(0, px(16f), 0, px(16f))
            background = GradientDrawable(GradientDrawable.Orientation.BL_TR, colours).apply { cornerRadius = act.dp(28f) }
        }
        fun refresh() {
            cards.removeAllViews()
            list.forEach { a ->
                val here = agents.installed(a)
                val on = a.id == picked
                cards.addView(LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(16f), px(14f), px(16f), px(14f))
                    background = GradientDrawable().apply { cornerRadius = act.dp(22f); setColor(look.card); setStroke(px(if (on) 2f else 1f), if (on) colours[0] else Wash.alpha(look.ink, 0.1f)) }
                    act.store.resolve(a.app)?.let { app -> act.icons[app]?.let { b -> addView(ImageView(act).apply { setImageBitmap(b) }, LinearLayout.LayoutParams(px(40f), px(40f)).apply { marginEnd = px(14f) }) } }
                    addView(LinearLayout(act).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(text(a.name, 17f, look.ink, true))
                        addView(text(if (here) "On this phone" else "Not installed", 13f, look.soft))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    if (!here) addView(text("Get", 15f, colours[0], true).apply {
                        setPadding(px(14f), px(8f), px(14f), px(8f))
                        background = GradientDrawable().apply { cornerRadius = act.dp(18f); setColor(Wash.alpha(colours[0], 0.12f)) }
                        setOnClickListener { away = true; runCatching { act.startActivity(agents.store(a)) } }
                    })
                    else addView(View(act).apply {
                        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; if (on) setColor(colours[0]) else setStroke(px(2f), Wash.alpha(look.ink, 0.3f)) }
                    }, LinearLayout.LayoutParams(px(20f), px(20f)))
                    setOnClickListener { if (here) { picked = a.id; refresh() } else { away = true; runCatching { act.startActivity(agents.store(a)) } } }
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(10f) })
            }
            val p = list.firstOrNull { it.id == picked }
            go.text = if (p != null) "Continue with ${p.name}" else "Continue without one"
        }
        refresh()
        col.addView(cards)
        go.setOnClickListener {
            val p = list.firstOrNull { it.id == picked }?.takeIf(agents::installed)
            if (p == null) { agents.asked = true; close(); act.offerHome() }
            else { agents.choose(p.id); close(); act.reload(); act.notice("${p.name} will help you", null); act.offerHome() }
        }
        col.addView(go, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8f) })
        col.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(14f), 0, 0)
            addView(text(if (none) "" else "Skip for now", 15f, look.soft, true).apply { setPadding(0, px(8f), 0, px(8f)); setOnClickListener { agents.asked = true; close(); act.offerHome() } }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(text("agents.cue · Edit this", 13f, look.soft).apply {
                setPadding(0, px(8f), 0, px(8f))
                setOnClickListener { close(); act.askAgent("Please help me change agents.cue in my Boldly folder (the list of AI apps Boldly offers, and which is the default). Format: {\"default\": id, \"agents\": [{\"id\", \"name\", \"app\": package}]}.", "Edit agents.json") }
            })
        })
        root.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        // Skip stays above Android's buttons or gesture bar.
        root.setOnApplyWindowInsetsListener { _, insets ->
            col.setPadding(px(24f), 0, px(24f), px(28f) + insets.getInsets(android.view.WindowInsets.Type.systemBars()).bottom)
            insets
        }
        act.stage.addView(root, FrameLayout.LayoutParams(-1, -1))
        root.requestApplyInsets()
        root.alpha = 0f; root.animate().alpha(1f).setDuration(300).start()
        shown = root
    }

    val showing get() = shown != null

    fun close(now: Boolean = false) {
        val v = shown ?: return
        shown = null
        if (now) act.stage.removeView(v) else v.animate().alpha(0f).setDuration(200).withEndAction { act.stage.removeView(v) }.start()
    }

    // Home left for another app: the choice doesn't wait over home. It is
    // asked again on the next start, or on return from Get.
    fun left() { if (!away) close(now = true) }

    // Home is back: a store visit from here brings the choice back.
    fun back() { if (!away) return; away = false; if (!agents.asked) show() }

    private fun text(t: String, size: Float, colour: Int, medium: Boolean = false) = TextView(act).apply {
        text = t; textSize = size; setTextColor(colour)
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}
