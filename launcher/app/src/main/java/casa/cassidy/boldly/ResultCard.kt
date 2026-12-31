package casa.cassidy.boldly

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import casa.cassidy.boldly.kit.Picture
import casa.cassidy.boldly.kit.ResultView
import java.util.concurrent.Executors
import java.util.concurrent.Future

// A capability's answer as a card near the bottom of home, in its group's
// colour. It opens at once, waiting with Cancel, then shows the answer
// drawn as what it is (Show), with actions that fit: Open in maps and the
// nearest name for a place, Copy, Add to home, See details for the raw
// data. It closes with its X, a swipe sideways, a tap anywhere outside it
// (that tap still reaches what is under it), Back, or when another screen
// opens. A bare "Done" goes by itself after a few seconds.
class ResultCard(private val act: HomeActivity) {
    private val look get() = act.setup.look
    private val work = Executors.newCachedThreadPool()
    private var holder: View? = null
    private var job: Future<*>? = null

    private fun dp(v: Float) = act.dp(v)
    private fun px(v: Float) = act.dp(v).toInt()

    // Runs it and shows what comes back, drawn by ResultView (plots,
    // tables, meters, places). `other` takes answers that need more than a
    // card (a permission, a whole list screen); true closes the card.
    // view: the view to show it in when it fits (a widget's); title: a
    // name of the person's own (one of theirs that is just this reading);
    // widget: the reading on home it was opened from.
    fun run(name: String, params: JSONObject, cause: String, view: String = "", title: String? = null, widget: String? = null, other: (Engine.Result) -> Boolean = { false }) {
        val c = open(name, title)
        c.params = params; c.title = title ?: act.engine.title(name); c.widget = widget
        c.view.prefer = view
        if (widget != null) c.view.onPicked = { k -> act.setReadingView(widget, k) }
        if (name.endsWith(".watch")) { c.view.run(name, params, cause); return }
        c.view.loading(scan = name.endsWith(".scan") || name.endsWith(".listen") || name.endsWith(".echo") || name == "location.get")
        job = work.submit {
            val r = act.engine.run(name, params, cause)
            if (Thread.currentThread().isInterrupted) return@submit
            act.main.post {
                if (holder !== c.holder) return@post
                when {
                    r.denied || other(r) -> close()
                    r.ok -> { c.view.show(name, r.value); if (bare(name, r.value)) act.main.postDelayed({ if (holder === c.holder) close() }, 3500) }
                    else -> c.view.failed(r.error ?: "That didn't work")
                }
            }
        }
    }

    private inner class Card(val name: String, val holder: View, val box: LinearLayout, val view: ResultView, val actions: LinearLayout, val colour: Int) {
        var params = JSONObject()
        var title = ""
        var widget: String? = null
        init {
            view.onFailed = { msg -> if (msg == "Cancelled") close() else { actions.removeAllViews(); actions.addView(chip("Try again", colour) { run(name, params, "menu", view.kind, title, widget) }) } }
            view.onShown = { said, v, place -> shown(said, v, place) }
        }

        private fun shown(said: String, v: Any?, place: JSONObject?) {
            actions.removeAllViews()
            val verb = act.engine.verb(name)
            if (place != null) {
                val la = place.optDouble("lat"); val lo = place.optDouble("lon")
                val near = TextView(act).apply { textSize = 15f; setTextColor(look.ink); visibility = View.GONE; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
                box.addView(near, 2)
                work.execute {
                    val n = runCatching {
                        @Suppress("DEPRECATION")
                        android.location.Geocoder(act).getFromLocation(la, lo, 1)?.firstOrNull()?.let { a ->
                            listOfNotNull(a.thoroughfare?.let { t -> listOfNotNull(t, a.subThoroughfare).joinToString(" ") }, a.locality ?: a.subAdminArea, a.countryName).distinct().joinToString(", ")
                        }
                    }.getOrNull()
                    if (!n.isNullOrEmpty()) act.main.post { near.text = "Near $n"; near.visibility = View.VISIBLE }
                }
            }
            actions.addView(chip("Copy", colour) {
                act.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(act.engine.title(name), said + (place?.let { "\n${it.optDouble("lat")}, ${it.optDouble("lon")}" } ?: "")))
                act.notice("Copied", null)
            })
            // A reading goes on home as it looks now (the view picked above), as a widget.
            when {
                verb != null && verb.reads && widget == null && !name.endsWith(".watch") -> actions.addView(chip("Add to home as ${ResultView.viewName(view.kind).lowercase()}", colour) { close(); act.addReading(name, params, view.kind, title, v) }.also { c ->
                    view.onPicked = { k -> c.text = "Add to home as ${ResultView.viewName(k).lowercase()}" }
                })
                verb != null && !verb.reads -> actions.addView(chip("Add to home", colour) { close(); act.putOnHome(name) })
            }
        }
    }

    private fun open(name: String, title: String? = null): Card {
        close(now = true)
        val verb = act.engine.verb(name)
        val colour = verb?.let { Color.parseColor(act.engine.groupOf(it.entity).colour) } ?: look.accent
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16f), px(8f), px(6f), px(14f))
            background = GradientDrawable().apply { cornerRadius = dp(24f); setColor(look.card); setStroke(px(1f), Wash.alpha(colour, 0.35f)) }
            elevation = dp(10f)
            isClickable = true
        }
        val head = TextView(act).apply { text = (title ?: act.engine.title(name)).uppercase(); textSize = 11f; setTextColor(colour); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); letterSpacing = 0.14f; setPadding(px(10f), 0, 0, 0) }
        val close = ImageView(act).apply {
            setImageDrawable(act.getDrawable(R.drawable.g_close)?.mutate()?.apply { setTint(look.soft) })
            contentDescription = "Close"; setPadding(px(11f), px(11f), px(11f), px(11f))
            setOnClickListener { close() }
        }
        box.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(act.capabilityIcon(verb?.glyph ?: "routine", colour), LinearLayout.LayoutParams(px(26f), px(26f)))
            addView(head, LinearLayout.LayoutParams(0, -2, 1f))
            addView(close, LinearLayout.LayoutParams(px(42f), px(42f)))
        })
        val view = ResultView(act, look, Wash.colours(act.setup)).apply { setPadding(0, px(2f), px(10f), 0) }
        box.addView(view)
        val actions = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(12f), 0, 0) }
        box.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(actions) })

        // The holder never takes a touch: one outside the card closes it and
        // goes on to whatever is underneath.
        val h = object : FrameLayout(act) {
            override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
                if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN && !inside(box, e)) { close(); return false }
                return super.dispatchTouchEvent(e)
            }
        }
        val swipe = SwipeAway(act) { close(now = true) }.apply { addView(box) }
        h.addView(swipe, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { val m = px(12f); setMargins(m, 0, m, act.aboveDock()) })
        act.stage.addView(h, FrameLayout.LayoutParams(-1, -1))
        box.translationY = dp(28f); box.alpha = 0f
        box.animate().translationY(0f).alpha(1f).setDuration(220).start()
        holder = h
        return Card(name, h, box, view, actions, colour)
    }

    private fun inside(v: View, e: android.view.MotionEvent): Boolean {
        val r = android.graphics.Rect(); v.getGlobalVisibleRect(r)
        return r.contains(e.rawX.toInt(), e.rawY.toInt())
    }

    val showing get() = holder != null

    fun close(now: Boolean = false) {
        job?.cancel(true); job = null
        val h = holder ?: return
        holder = null
        if (now) act.stage.removeView(h) else h.animate().alpha(0f).setDuration(150).withEndAction { act.stage.removeView(h) }.start()
    }

    // Nothing to look at: a routine or an action that only did its thing.
    private fun bare(name: String, v: Any?): Boolean {
        if (v != null && v != JSONObject.NULL && !(v is JSONObject && v.length() == 0) && !(v is String && v.isBlank())) return false
        return act.engine.verb(name)?.reads != true
    }

    // The answer in one sentence, never JSON: the verb's field meanings,
    // then Picture.
    fun says(name: String, v: Any?): String = act.engine.verb(name)?.says(v) ?: Picture.of(name, v).says.ifEmpty { "${act.engine.title(name)}: done" }

    private fun chip(t: String, colour: Int, run: () -> Unit) = TextView(act).apply {
        text = t; textSize = 14f; setTextColor(colour); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(px(14f), px(8f), px(14f), px(8f))
        background = GradientDrawable().apply { cornerRadius = dp(18f); setColor(Wash.alpha(colour, 0.13f)) }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8f) }
        setOnClickListener { run() }
    }
}
