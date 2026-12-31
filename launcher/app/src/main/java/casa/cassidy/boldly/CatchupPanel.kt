package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.speech.tts.TextToSpeech
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

// Catch-up: a calm line under the clock and, on a tap, a panel that comes
// down from the top. People first; a tap opens one in its app, with Reply, Later and Clear;
// what can wait folded at the end. Nothing is sent without a tap on Send,
// and nothing goes to the agent without the person seeing exactly what.
// The capabilities underneath (catchup.list, notification.*) are the same
// ones routines and agents use.
class CatchupPanel(private val act: HomeActivity) {
    private companion object { const val TRANSLATE = 7311 }
    private val look get() = act.setup.look
    private val io = Executors.newSingleThreadExecutor()
    private fun px(v: Float) = act.dp(v).toInt()
    private val hm = SimpleDateFormat("HH:mm", Locale.getDefault())

    private var root: FrameLayout? = null
    private var sheet: FrameLayout? = null
    private var data = JSONObject()
    private var notes: List<Note>? = null
    // The last three days (History.kt) and the apps hidden from catch-up.
    private var earlier: List<Seen> = emptyList()
    private var hideApps: Set<String> = emptySet()
    private var names: List<String> = emptyList()
    // Held by quiet times (Quiet.kt), with when each comes back; Show now
    // shows what's held now, for the rest of this quiet time.
    private var held: List<Pair<Note, Long>> = emptyList()
    private var freed = 0L
    // The morning brief or evening wrap while it's due (Brief.kt): it takes
    // the line's place until catch-up has been opened once.
    private var brief: Brief.Said? = null
    // Cleared or put off here, by key, and when: out of catch-up at once,
    // without waiting for Android. Dropped once Android has removed them;
    // one still there after 20 seconds refused, so it quietly comes back.
    private val hidden = HashMap<String, Long>()
    private var busy = false
    // Translations a translator app sent back, by the words they translate;
    // kept only while Boldly runs.
    private val translated = HashMap<String, String>()
    private var translating: String? = null
    private var cheer: Runnable? = null
    private var tts: TextToSpeech? = null

    val showing get() = root != null || sheet != null

    // ---- the line under the clock ----

    val line: LinearLayout = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setOnClickListener { tap() }
    }

    // The line, or the date when the line is away.
    fun tap() {
        if (Inbox.connected) open()
        else { brief?.let { Inbox.putAway(act, it.kind); brief = null; redo() }; explain() }
    }
    private val pill = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val dot = TextView(act).apply { gravity = Gravity.CENTER; textSize = 12f; typeface = Typeface.DEFAULT_BOLD }
    private val words = TextView(act).apply { textSize = 15f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    private val under = TextView(act).apply { textSize = 13f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }

    init {
        pill.setPadding(px(12f), px(10f), px(16f), px(10f))
        pill.addView(dot, LinearLayout.LayoutParams(px(22f), px(22f)).apply { marginEnd = px(10f) })
        pill.addView(words, LinearLayout.LayoutParams(-2, -2, 1f))
        line.addView(pill, LinearLayout.LayoutParams(-2, -2))
        line.addView(under, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(6f); marginStart = px(4f) })
        line.contentDescription = "Catch up"
        Inbox.listen { refresh() }
    }

    // Whether home shows the line: home.cue `catchup: false` turns it off.
    var on = true

    fun refresh(): Unit = io.execute {
        val n = runCatching { if (Inbox.connected) Inbox.notes(act) else null }.getOrNull()
        val hide = runCatching { Inbox.hidden(act) }.getOrDefault(emptySet())
        val mine = runCatching { Inbox.names(act) }.getOrDefault(emptyList())
        val past = runCatching { Inbox.history(act).read(hide = hide) }.getOrDefault(emptyList())
        val b = runCatching { Inbox.due(act)?.let { Inbox.brief(act, it) } }.getOrNull()
        runCatching { AppMessages.fetch(act) { refresh() } }
        val ask = runCatching { AppMessages.waiting(act.engine).filter { !asked.getBoolean(it.key, false) } }.getOrDefault(emptyList())
        act.main.post {
            msgs = AppMessages.shown
            askFor = ask
            brief = b
            notes = n
            hideApps = hide
            names = mine
            earlier = past
            if (n != null) {
                val now = System.currentTimeMillis()
                val there = n.mapTo(HashSet()) { it.key }
                hidden.entries.removeAll { (k, at) -> k !in there || now - at > 20_000L }
            }
            redo(fillPanel = true)
        }
    }

    // Catch-up from what Boldly already holds, minus what was just cleared.
    private fun redo(fillPanel: Boolean = false) {
        val n = notes
        // An app whose messages come straight from it: its notifications would show them twice.
        val direct = AppMessages.answering
        val split = n?.let { Inbox.split(act, it.filter { x -> x.key !in hidden && x.pkg !in hideApps && x.pkg !in direct }, freed = freed) }
        held = split?.held.orEmpty()
        val d = split?.let { Catchup.digest(it.shown, names = names) }
        data = d ?: JSONObject()
        paintLine(d)
        if (fillPanel && root != null && d != null) fill()
    }

    private fun paintLine(d: JSONObject?) {
        if (!on) { line.visibility = View.GONE; return }
        pill.background = GradientDrawable().apply { cornerRadius = act.dp(22f); setColor(look.glass) }
        words.setTextColor(look.ink); under.setTextColor(look.soft)
        val people = visiblePeople(d)
        val m = openMsgs()
        val was = busy
        busy = d != null && people.isNotEmpty() || m.isNotEmpty()
        val b = brief
        when {
            b != null -> {
                cheer?.let { act.main.removeCallbacks(it) }; cheer = null
                mark(false, ""); dot.text = if (b.kind == "morning") "☀" else "☾"
                dot.setTextColor(look.accent)
                dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Wash.alpha(look.accent, 0.14f)) }
                dot.visibility = View.VISIBLE
                words.text = b.hello + " " + b.says
                under.visibility = View.GONE
                show()
            }
            d == null && m.isEmpty() -> {
                mark(false, "")
                words.text = "See who wrote, right here"
                under.text = "Tap to let Boldly read your notifications, on this phone only"
                under.visibility = View.VISIBLE
                show()
            }
            people.isEmpty() && m.isEmpty() -> {
                under.visibility = View.GONE
                // A short reward right after the last one goes, then home is
                // just the time and date (tap the date to open catch-up).
                if (was) {
                    mark(true, ""); words.text = "All caught up"; show()
                    cheer?.let { act.main.removeCallbacks(it) }
                    cheer = Runnable { cheer = null; if (!busy) line.animate().alpha(0f).setDuration(400).withEndAction { if (!busy) line.visibility = View.GONE }.start() }.also { act.main.postDelayed(it, 3000) }
                } else if (cheer == null) line.visibility = View.GONE
            }
            else -> {
                cheer?.let { act.main.removeCallbacks(it) }; cheer = null
                mark(false, (people.size + m.size).toString())
                words.text = listOfNotNull(d?.takeIf { people.isNotEmpty() }?.let(::sentence), msgSentence(m)).joinToString(" · ")
                under.visibility = View.GONE
                show()
            }
        }
    }

    private fun show() {
        line.animate().cancel()
        line.alpha = 1f
        line.visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun mark(done: Boolean, n: String) {
        val green = if (look.dark) 0xFF5FD1A0.toInt() else 0xFF1E9F6F.toInt()
        dot.text = if (done) "✓" else n
        dot.setTextColor(if (done) green else Color.WHITE)
        dot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (done) Wash.alpha(green, 0.16f) else look.accent) }
        dot.visibility = if (done || n.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun sentence(d: JSONObject) = d.optString("says")

    private fun visiblePeople(d: JSONObject?): List<JSONObject> {
        val a = d?.optJSONArray("people") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    private fun hide(keys: List<String>) { val now = System.currentTimeMillis(); keys.forEach { hidden[it] = now } }
    private fun unhide(keys: List<String>) { keys.forEach { hidden.remove(it) } }

    private fun waitCount(d: JSONObject): Int {
        val w = d.optJSONObject("wait") ?: return 0
        return w.getJSONArray("groups").length() + w.getJSONArray("apps").length() + w.getJSONObject("mail").getJSONArray("keys").length()
    }

    private fun id(p: JSONObject) = p.optString("pkg") + "/" + p.optString("who")

    // ---- asking for access (prominent disclosure, then Settings) ----

    private fun explain() {
        val body = column(px(22f), px(20f))
        body.addView(text("Catch up on your phone", 22f, look.ink, true))
        body.addView(text("To show who wrote and who called, Boldly reads your notifications. They stay on this phone: nothing is sent to us or anyone. " +
            "You can reply, open, clear or hide each one from here, and only you decide what to share with your assistant.", 15f, look.soft).apply {
            setPadding(0, px(8f), 0, px(16f)); setLineSpacing(0f, 1.2f)
        })
        body.addView(button("Allow in Settings", true) { closeSheet(); toSettings() })
        body.addView(text("Not now", 15f, look.soft, true).apply { gravity = Gravity.CENTER; setPadding(0, px(14f), 0, px(4f)); setOnClickListener { closeSheet() } }, LinearLayout.LayoutParams(-1, -2))
        showSheet(body)
    }

    // Off to Android's notification access page; back on home, resumed()
    // sees what happened.
    private val prefs get() = act.getSharedPreferences("boldly-catchup", android.content.Context.MODE_PRIVATE)
    private fun toSettings() {
        prefs.edit().putLong("asked", System.currentTimeMillis()).apply()
        runCatching { act.startActivity(Inbox.settings(act)) }
    }

    // Home is back on screen. Access on now: straight into catch-up. Still
    // off after a try, and Boldly wasn't installed from a store: Android's
    // restricted settings block, so show how to lift it.
    fun resumed() {
        val asked = prefs.getLong("asked", 0L)
        if (asked == 0L || System.currentTimeMillis() - asked > 15 * 60_000L) { refresh(); return }
        act.main.postDelayed({
            if (Inbox.connected) { prefs.edit().remove("asked").remove("appInfo").apply(); closeSheet(); refresh(); act.main.postDelayed({ open() }, 250) }
            else if (!fromStore()) restricted()
            else { prefs.edit().remove("asked").apply(); refresh() }
        }, 400)
    }

    // Installed by a store (Play, F-Droid, …): the block doesn't apply there.
    private fun fromStore(): Boolean {
        val by = runCatching { act.packageManager.getInstallSourceInfo(act.packageName).installingPackageName }.getOrNull() ?: return false
        return by in setOf("com.android.vending", "org.fdroid.fdroid", "org.fdroid.basic", "com.aurora.store", "app.accrescent.client",
            "foundation.e.apps", "com.machiav3lli.fdroid", "com.looker.droidify", "dev.imranr.obtainium", "com.amazon.venezia", "com.sec.android.app.samsungapps")
    }

    private fun restricted() {
        val wentInfo = prefs.getBoolean("appInfo", false)
        // Shown once per try: Home or another app later doesn't bring it back.
        // Open App info and Turn on notification access each start a new try.
        prefs.edit().remove("asked").apply()
        val body = column(px(22f), px(20f))
        body.addView(text("Android held it back", 22f, look.ink, true))
        body.addView(text("Boldly didn't come from an app store, so Android blocks notification access until you allow it once. It takes three taps:", 15f, look.soft).apply {
            setPadding(0, px(8f), 0, px(12f)); setLineSpacing(0f, 1.2f)
        })
        listOf("Open Boldly's App info", "Tap ⋮ at the top right, then Allow restricted settings", "Come back and turn on notification access").forEachIndexed { i, t ->
            body.addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(5f), 0, px(5f))
                val done = wentInfo && i < 2
                addView(text(if (done) "✓" else "${i + 1}", 13f, if (done) look.accent else Color.WHITE, true).apply {
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (done) Wash.alpha(look.accent, 0.15f) else look.accent) }
                }, LinearLayout.LayoutParams(px(24f), px(24f)).apply { marginEnd = px(12f) })
                addView(text(t, 15f, look.ink), LinearLayout.LayoutParams(0, -2, 1f))
            })
        }
        body.addView(button("Open App info", !wentInfo) {
            prefs.edit().putLong("asked", System.currentTimeMillis()).putBoolean("appInfo", true).apply()
            closeSheet()
            runCatching { act.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", act.packageName, null))) }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(16f) })
        body.addView(button("Turn on notification access", wentInfo) { closeSheet(); toSettings() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10f) })
        body.addView(text("Not now", 15f, look.soft, true).apply {
            gravity = Gravity.CENTER; setPadding(0, px(14f), 0, px(4f))
            setOnClickListener { prefs.edit().remove("asked").remove("appInfo").apply(); closeSheet() }
        }, LinearLayout.LayoutParams(-1, -2))
        showSheet(body)
    }

    // ---- the panel from the top ----

    private lateinit var list: LinearLayout
    private lateinit var head: TextView
    private lateinit var stamp: TextView
    private var card: LinearLayout? = null
    // How tall the list may grow: the panel wraps what's in it, so it shrinks
    // as things are cleared, and stops short of the dock and of the Undo pill.
    private var most = Int.MAX_VALUE
    private var barsBottom = 0
    private var fitTop: View? = null

    @SuppressLint("ClickableViewAccessibility")
    fun open() {
        if (root != null) return
        val r = FrameLayout(act).apply {
            setBackgroundColor(if (look.dark) 0x99080C1C.toInt() else 0x55101626)
            isClickable = true
            setOnClickListener { close() }
        }
        val c = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, act.dp(28f), act.dp(28f), act.dp(28f), act.dp(28f)); setColor(look.paper) }
            elevation = act.dp(12f); isClickable = true
        }
        stamp = text("", 13f, look.soft)
        head = text("", 21f, look.ink, true).apply { setLineSpacing(0f, 1.1f) }
        val say = FrameLayout(act).apply {
            addView(ImageView(act).apply { setImageDrawable(act.getDrawable(Glyphs.of("speak"))!!.mutate().apply { setTint(look.accent) }) }, FrameLayout.LayoutParams(px(20f), px(20f), Gravity.CENTER))
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Wash.alpha(look.accent, 0.12f)) }
            contentDescription = "Read it to me"
            setOnClickListener { readAloud() }
        }
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP
            setPadding(px(22f), 0, px(16f), px(10f))
            addView(column(0, 0).apply { addView(stamp); addView(head) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(say, LinearLayout.LayoutParams(px(42f), px(42f)).apply { marginStart = px(10f) })
        }
        list = column(px(14f), 0)
        val scroll = object : ScrollView(act) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(most, View.MeasureSpec.AT_MOST))
        }.apply { isVerticalScrollBarEnabled = false; addView(list); clipToPadding = false; setPadding(0, 0, 0, px(8f)) }
        val handle = View(act).apply { background = GradientDrawable().apply { cornerRadius = act.dp(2f); setColor(Wash.alpha(look.ink, 0.2f)) } }
        c.addView(top)
        c.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        c.addView(handle, LinearLayout.LayoutParams(px(44f), px(4f)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(8f); bottomMargin = px(12f) })
        r.addView(c, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        // Up on the panel puts it away, the way it came.
        var y0 = 0f
        val swipe = View.OnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { y0 = e.rawY; false }
                MotionEvent.ACTION_MOVE -> { val dy = e.rawY - y0; if (dy < 0) c.translationY = dy; dy < -px(8f) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (c.translationY < -px(80f)) close() else c.animate().translationY(0f).setDuration(160).start(); false
                }
                else -> false
            }
        }
        handle.setOnTouchListener(swipe); top.setOnTouchListener(swipe)
        r.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            c.setPadding(0, bars.top + px(16f), 0, 0)
            barsBottom = bars.bottom
            c.post { fit() }
            insets
        }
        act.stage.addView(r, FrameLayout.LayoutParams(-1, -1))
        root = r; card = c; fitTop = top
        fill()
        r.requestApplyInsets()
        r.alpha = 0f; c.translationY = -act.dp(320f)
        r.animate().alpha(1f).setDuration(180).start()
        c.animate().translationY(0f).setDuration(260).setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start()
        act.backCallback(true)
        refresh()
    }

    // Stops above the dock (home's apps stay in sight) with room for the
    // Undo pill, so the pill never sits on the panel's edge.
    private fun fit() {
        val c = card ?: return
        val top = fitTop ?: return
        val max = act.stage.height - act.aboveDock() - barsBottom - px(72f)
        val m = (max - c.paddingTop - top.height - px(24f)).coerceAtLeast(px(160f))
        if (m != most) { most = m; c.requestLayout() }
    }

    fun close(now: Boolean = false) {
        // Leaving home: a question sheet (access, Android held it back) goes too.
        if (now) closeSheet(now = true)
        tts?.stop()
        val r = root ?: return
        root = null
        Inbox.saw(act)
        brief?.let { Inbox.putAway(act, it.kind); brief = null }
        val c = card
        if (now || c == null) act.stage.removeView(r)
        else { c.animate().translationY(-c.height.toFloat()).setDuration(200).start(); r.animate().alpha(0f).setDuration(200).withEndAction { act.stage.removeView(r) }.start() }
        redo()
    }

    // Back: a sheet first, then the panel.
    fun back(): Boolean {
        if (sheet != null) { closeSheet(); return true }
        if (root != null) { close(); return true }
        return false
    }

    private fun fill() {
        val d = data
        val people = visiblePeople(d)
        val seen = Inbox.seen(act)
        stamp.text = hm.format(Date()) + if (seen > 0) " · since ${hm.format(Date(seen))}" else ""
        head.text = if (d.has("people")) sentence(d) else "Catch up"
        list.removeAllViews()
        brief?.let { list.addView(briefCard(it), gap()) }
        if (held.isNotEmpty()) list.addView(heldCard(), gap())
        askFor.firstOrNull()?.let { o -> list.addView(askCard(o), gap()) }
        openMsgs().forEach { m -> list.addView(swipeable(msgCard(m)) { w -> putAway(w, m) }, gap()) }
        people.forEach { p -> list.addView(swipeable(person(p)) { w -> clear(w, p, keysOf(p)) }, gap()) }
        d.optJSONObject("wait")?.let { w -> if (waitCount(d) > 0 || w.getJSONObject("codes").getJSONArray("fresh").length() > 0) list.addView(waiting(w), gap()) }
        if (people.isEmpty() && waitCount(d) == 0 && openMsgs().isEmpty()) list.addView(text("Nothing waiting. Enjoy the quiet.", 15f, look.soft).apply { setPadding(px(10f), px(6f), 0, px(10f)) })
        val foot = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(4f), 0, px(4f), 0) }
        if (people.isNotEmpty() || waitCount(d) > 0) {
            foot.addView(action("Sum up with ${act.agentName()}", agentColour(), true) { sumUp() }, LinearLayout.LayoutParams(0, -2, 1f))
            foot.addView(action("Clear all", look.soft) { clearAll() })
            list.addView(foot)
        }
        // What's still on the phone shows above; the rest of the three days here.
        val now = notes.orEmpty().filter { it.key !in hidden }.mapNotNull { History.entry(it, hideApps)?.id }.toSet()
        val past = earlier.filter { it.id !in now }
        if (past.isNotEmpty()) list.addView(earlierCard(past), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6f); bottomMargin = px(10f) })
        card?.post { fit() }
    }

    // ---- messages straight from apps (AppMessages) ----

    private var msgs: List<AppMessages.Msg> = emptyList()
    private var askFor: List<Offers.Offer> = emptyList()
    private val putAside = HashSet<String>()
    private val asked = act.getSharedPreferences("boldly-app-messages", android.content.Context.MODE_PRIVATE)
    private val pictures = HashMap<String, android.graphics.Bitmap?>()

    private fun openMsgs() = msgs.filter { it.key !in putAside }

    private fun msgSentence(m: List<AppMessages.Msg>): String? = when {
        m.isEmpty() -> null
        m.size == 1 -> "${m[0].title.ifEmpty { m[0].from }} in ${m[0].label}"
        m.map { it.label }.distinct().size == 1 -> "${m.size} messages in ${m[0].label}"
        else -> "${m.size} messages in your apps"
    }

    // Asked once per app: say Always to its messages, or not now (never asked again).
    private fun askCard(o: Offers.Offer): View = card(soft = true).apply {
        addView(text("Show ${o.label}'s messages here?", 16f, look.ink, true))
        addView(text("${o.label} can hand Boldly your messages and alerts, with their pictures and links, and mark them read when you do. Pick Always on the next card so they keep coming.", 14f, look.soft).apply { setPadding(0, px(4f), 0, px(4f)) })
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(action("Show them", look.accent, true) {
                asked.edit().putBoolean(o.key, true).apply()
                io.execute { act.engine.run("${o.name}.message.since", JSONObject().put("limit", 1), "catch-up card"); refresh() }
            })
            addView(action("Not now", look.soft) { asked.edit().putBoolean(o.key, true).apply(); askFor = askFor - o; fill() })
        })
    }

    private fun msgCard(m: AppMessages.Msg): View {
        val c = card()
        val urgent = m.level == "urgent" || m.level == "high"
        val ring = if (urgent) (if (look.dark) 0xFFFF7A66.toInt() else 0xFFD8432E.toInt()) else appColour(m.pkg, false)
        if (urgent) c.background = GradientDrawable().apply { cornerRadius = act.dp(20f); setColor(look.card); setStroke(px(2f), ring) }
        val headRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        headRow.addView(avatar(m.from, ring, false), LinearLayout.LayoutParams(px(40f), px(40f)).apply { marginEnd = px(12f) })
        val words = column(0, 0)
        val meta = listOfNotNull(m.label, if (m.level == "urgent") "urgent" else null, hm.format(Date(m.at))).joinToString(" · ")
        words.addView(TextView(act).apply {
            text = android.text.SpannableStringBuilder(m.title.ifEmpty { m.from }).apply {
                setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, 0)
                append("  "); val st = length; append(meta)
                setSpan(android.text.style.ForegroundColorSpan(if (urgent) ring else look.soft), st, length, 0)
                setSpan(android.text.style.RelativeSizeSpan(0.82f), st, length, 0)
            }
            textSize = 16f; setTextColor(look.ink); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        })
        if (m.title.isNotEmpty() && m.from.isNotEmpty()) words.addView(text(m.from, 13f, look.soft))
        if (m.text.isNotEmpty()) words.addView(text(m.text, 15f, look.ink).apply { setLineSpacing(0f, 1.15f); maxLines = 6; ellipsize = TextUtils.TruncateAt.END; setPadding(0, px(2f), 0, 0) })
        headRow.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(headRow)
        if (m.picture.isNotEmpty()) {
            val img = android.widget.ImageView(act).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; clipToOutline = true; visibility = View.GONE
                outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, act.dp(14f)) }
            }
            c.addView(img, LinearLayout.LayoutParams(-1, px(180f)).apply { topMargin = px(10f); marginStart = px(52f) })
            picture(m.picture) { b -> if (b != null) { img.setImageBitmap(b); img.visibility = View.VISIBLE } }
        }
        // A tap opens the app it came from.
        tappable(c) { act.store.resolve(m.pkg)?.let { a -> close(now = true); act.launch(a, android.graphics.Rect()) } }
        val acts = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(44f), px(4f), 0, 0) }
        if (m.link.isNotEmpty()) acts.addView(action("Open link", look.accent, true) {
            runCatching { act.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(m.link)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        })
        acts.addView(action("Mark read", look.soft) { markRead(c, m) })
        c.addView(acts)
        return c
    }

    // Read in the app too (its notification goes); what came after stays.
    private fun markRead(v: View, m: AppMessages.Msg) {
        putAside += m.key
        drop(v); paintLine(data)
        io.execute {
            val r = AppMessages.markRead(act, m)
            act.main.post {
                if (!r.ok) { putAside -= m.key; act.notice(r.error ?: "${m.label} didn't answer", null); fill() }
                refresh()
            }
        }
    }

    // Swiped away: gone from here, still unread in the app.
    private fun putAway(v: View, m: AppMessages.Msg) {
        putAside += m.key
        drop(v); paintLine(data)
        act.notice("Still unread in ${m.label}", "Undo" to { putAside -= m.key; redo(fillPanel = true) })
    }

    // A message's picture: https only, at most 4 MB, shrunk to card size, kept while Boldly runs.
    private fun picture(url: String, done: (android.graphics.Bitmap?) -> Unit) {
        if (pictures.containsKey(url)) { done(pictures[url]); return }
        io.execute {
            val b = runCatching {
                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 8000; c.readTimeout = 8000; c.instanceFollowRedirects = false
                try {
                    if (c.responseCode != 200 || c.contentLengthLong > 4L * 1024 * 1024) null
                    else {
                        val bytes = c.inputStream.use { inp ->
                            val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16 * 1024)
                            while (out.size() <= 4 * 1024 * 1024) { val n = inp.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                            out.toByteArray()
                        }
                        if (bytes.size > 4 * 1024 * 1024) null else {
                            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                            var sample = 1; while (o.outWidth / (sample * 2) >= 900) sample *= 2
                            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                        }
                    }
                } finally { c.disconnect() }
            }.getOrNull()
            act.main.post { pictures[url] = b; done(b) }
        }
    }

    // ---- held by quiet times ----

    private fun heldCard(): View = card(soft = true).apply {
        addView(text("HELD FOR LATER", 12f, look.soft).apply { letterSpacing = 0.08f })
        held.groupBy { it.first.app }.forEach { (app, list) ->
            val back = list.maxOf { it.second }
            addView(summary(app, "${list.size}, until ${hm.format(Date(back))}").apply { setPadding(0, px(6f), 0, 0) })
        }
        addView(action("Show now", look.accent) { freed = held.maxOf { it.second }; redo(fillPanel = true) }.apply { setPadding(0, px(10f), 0, px(2f)) })
    }

    // ---- the morning brief and the evening wrap ----

    private fun briefCard(b: Brief.Said): View = card(soft = true).apply {
        addView(text(b.hello, 16f, look.ink, true))
        b.rows.forEach { row ->
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP
                setPadding(0, px(8f), 0, 0)
                addView(text(row.mark, 13.5f, look.accent, true), LinearLayout.LayoutParams(px(52f), -2))
                addView(column(0, 0).apply {
                    addView(text(row.what, 15f, look.ink, true))
                    addView(text(row.sub, 13.5f, look.soft))
                }, LinearLayout.LayoutParams(0, -2, 1f))
            })
        }
        if (b.rows.isEmpty()) addView(text(b.says, 14.5f, look.soft).apply { setPadding(0, px(6f), 0, 0) })
    }

    // ---- the last three days ----

    private fun earlierCard(past: List<Seen>): View {
        val c = card(soft = true)
        val title = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        title.addView(text("EARLIER · LAST 3 DAYS", 12f, look.soft).apply { letterSpacing = 0.08f }, LinearLayout.LayoutParams(0, -2, 1f))
        val more = text("Tap to see", 13f, look.soft)
        title.addView(more)
        c.addView(title)
        val names = past.map { it.who }.distinct()
        val summary = text("${past.size} from " + when (names.size) {
            1 -> names[0]; 2 -> "${names[0]} and ${names[1]}"
            else -> "${names[0]}, ${names[1]} and ${names.size - 2} more"
        }, 14f, look.ink).apply { setPadding(0, px(6f), 0, px(8f)) }
        c.addView(summary)
        c.setOnClickListener {
            if (more.tag == "open") return@setOnClickListener
            more.tag = "open"; more.text = ""
            c.removeView(summary)
            var day = ""
            past.forEach { e ->
                val d = dayOf(e.at)
                if (d != day) { day = d; c.addView(text(d, 13f, look.soft, true).apply { setPadding(0, px(12f), 0, px(2f)) }) }
                c.addView(pastRow(e))
            }
            c.addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(-px(8f), px(6f), 0, 0)
                addView(action("Forget all three days", look.soft) {
                    io.execute { Inbox.history(act).forgetAll() }
                    earlier = emptyList(); fill()
                    act.notice("Forgotten", null)
                })
            })
        }
        return c
    }

    private fun pastRow(e: Seen): View {
        val row = column(0, px(4f))
        row.addView(TextView(act).apply {
            text = android.text.SpannableStringBuilder(e.who).apply {
                setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, 0)
                append("  "); val s = length; append("${e.app} · ${hm.format(Date(e.at))}")
                setSpan(android.text.style.ForegroundColorSpan(look.soft), s, length, 0)
                setSpan(android.text.style.RelativeSizeSpan(0.85f), s, length, 0)
            }
            textSize = 14f; setTextColor(look.ink); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(text(e.text, 14f, look.ink).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.1f) })
        val a = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(-px(8f), 0, 0, 0) }
        if (act.store.find(e.pkg) != null) tappable(row) { act.store.find(e.pkg)?.let { close(now = true); act.launch(it, android.graphics.Rect()) } }
        a.addView(action("Forget", look.soft) {
            io.execute { Inbox.history(act).forget(e.id) }
            earlier = earlier.filter { it.id != e.id }
            row.animate().alpha(0f).setDuration(150).withEndAction { (row.parent as? LinearLayout)?.removeView(row) }.start()
        })
        a.addView(action("Hide ${e.app}", look.soft) { hideApp(e.pkg, e.app) })
        row.addView(a)
        return row
    }

    private fun dayOf(at: Long): String {
        val c = Calendar.getInstance(); val today = c.get(Calendar.DAY_OF_YEAR) to c.get(Calendar.YEAR)
        c.add(Calendar.DAY_OF_YEAR, -1); val yesterday = c.get(Calendar.DAY_OF_YEAR) to c.get(Calendar.YEAR)
        c.timeInMillis = at; val d = c.get(Calendar.DAY_OF_YEAR) to c.get(Calendar.YEAR)
        return when (d) { today -> "Today"; yesterday -> "Yesterday"; else -> SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(at)) }
    }

    // The names you go by (catchup.cue `names`): a group message that names
    // you comes up with the people. Kept in the file, so an agent can set it too.
    private fun namesSheet() {
        val body = column(px(22f), px(18f))
        body.addView(text("Names you go by", 20f, look.ink, true))
        body.addView(text("A group message with one of these comes up with the people, not under Can wait. Separate them with commas.", 14f, look.soft).apply { setPadding(0, px(6f), 0, px(12f)) })
        val field = EditText(act).apply {
            setText(names.joinToString(", ")); setSelection(text.length); hint = "Sam, Sammy"; textSize = 16f; setTextColor(look.ink); setHintTextColor(look.soft)
            isSingleLine = true
            setPadding(px(14f), px(12f), px(14f), px(12f))
            background = GradientDrawable().apply { cornerRadius = act.dp(16f); setColor(Wash.alpha(look.ink, if (look.dark) 0.10f else 0.04f)); setStroke(px(1.5f), look.accent) }
        }
        body.addView(field, LinearLayout.LayoutParams(-1, -2))
        body.addView(button("Save", true) {
            val list = field.text.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            closeSheet()
            saveNames(list)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14f) })
        showSheet(body)
        field.requestFocus()
        field.postDelayed({ act.getSystemService(InputMethodManager::class.java).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }, 150)
    }

    private fun saveNames(list: List<String>) = io.execute {
        val f = act.folder
        val j = runCatching { f.catchup() }.getOrDefault(JSONObject())
        j.put("names", JSONArray(list))
        val problem = f.apply("catchup.cue", Cue.write(j, Cue.notes(runCatching { f.file("catchup").readText() }.getOrDefault(""))))
        act.main.post {
            if (problem != null) act.notice("Couldn't save: $problem", null)
            else { act.notice(if (list.isEmpty()) "Groups stay under Can wait" else "Groups that name you come up first", "Undo" to { act.undoLast() }); refresh() }
        }
    }

    // Leaves an app out of catch-up (catchup.cue `hide`) and forgets what was
    // kept from it. Undo puts the file back.
    private fun hideApp(pkg: String, app: String) = io.execute {
        val f = act.folder
        val j = runCatching { f.catchup() }.getOrDefault(JSONObject())
        val a = j.optJSONArray("hide") ?: JSONArray()
        if ((0 until a.length()).none { a.optString(it) == pkg }) a.put(pkg)
        j.put("hide", a)
        val problem = f.apply("catchup.cue", Cue.write(j, Cue.notes(runCatching { f.file("catchup").readText() }.getOrDefault(""))))
        if (problem == null) Inbox.history(act).forgetApp(pkg)
        act.main.post {
            if (problem != null) act.notice("Couldn't hide $app: $problem", null)
            else { act.notice("$app is hidden from catch-up", "Undo" to { act.undoLast() }); refresh() }
        }
    }

    private fun gap() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(10f) }

    private fun person(p: JSONObject): View {
        val c = card()
        val call = p.optJSONObject("calls")
        val isCall = p.optString("kind") == "call"
        val ring = appColour(p.optString("pkg"), isCall)
        val who = p.optString("who")
        val headRow = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        headRow.addView(avatar(who, ring, isCall), LinearLayout.LayoutParams(px(40f), px(40f)).apply { marginEnd = px(12f) })
        val words = column(0, 0)
        val meta = buildList {
            if (!isCall && p.optString("kind") != "notice") add(p.optString("app"))
            if (p.optInt("count") > 1) add(p.optInt("count").toString())
            call?.let { add(if (it.optInt("count") > 1) "missed ${it.optInt("count")} calls" else "missed call") }
            add(hm.format(Date(p.optLong("at"))))
        }.joinToString(" · ")
        words.addView(TextView(act).apply {
            text = android.text.SpannableStringBuilder(who).apply {
                setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, 0)
                append("  "); val s = length; append(meta)
                setSpan(android.text.style.ForegroundColorSpan(look.soft), s, length, 0)
                setSpan(android.text.style.RelativeSizeSpan(0.82f), s, length, 0)
            }
            textSize = 16f; setTextColor(look.ink); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        })
        val msgs = p.optJSONArray("messages") ?: JSONArray()
        val last = p.optString("last")
        val body = text(last, 15f, look.ink).apply { setLineSpacing(0f, 1.15f); maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setPadding(0, px(2f), 0, 0) }
        if (last.isNotEmpty()) words.addView(body)
        val done = translated[last]
        if (done != null) words.addView(text(done, 15f, look.soft).apply { setTypeface(typeface, Typeface.ITALIC); setLineSpacing(0f, 1.15f); setPadding(0, px(4f), 0, px(2f)) })
        else if (foreign(last)) words.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(text("Translate", 13f, look.accent, true).apply { setPadding(0, px(4f), px(14f), px(2f)); setOnClickListener { translate(last) } })
            addView(text("Ask ${act.agentName()}", 13f, look.soft, true).apply { setPadding(0, px(4f), px(10f), px(2f)); setOnClickListener { translateSheet(last) } })
        })
        headRow.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(headRow)
        // One tap anywhere on the card opens it in its app; the buttons below
        // still do their own thing.
        val keys = keysOf(p)
        tappable(c) { openIt(p.optString("open", keys.firstOrNull() ?: "")) }
        val pad = px(52f)
        val sug = p.optJSONArray("suggest") ?: JSONArray()
        if (p.opt("reply") is String && sug.length() > 0) {
            val chips = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until sug.length()) chips.addView(chip(sug.optString(i)) { replySheet(p, sug.optString(i)) })
            c.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(chips); setPadding(pad, px(10f), 0, 0); clipToPadding = false })
        }
        val acts = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(pad - px(8f), px(4f), 0, 0) }
        if (call != null && isCall) {
            acts.addView(action("Call back", if (look.dark) 0xFF5FD1A0.toInt() else 0xFF1E9F6F.toInt(), true) { press(p, Regex("call", RegexOption.IGNORE_CASE)) })
            acts.addView(action("Text", look.soft) { press(p, Regex("message|text|sms", RegexOption.IGNORE_CASE)) })
        } else {
            if (p.opt("reply") is String) acts.addView(action("Reply", look.soft) { replySheet(p, "") })
        }
        // The last few messages the phone kept, now that a tap opens the app.
        if (msgs.length() > 1) {
            lateinit var all: View
            all = action("See all", look.soft) {
                body.maxLines = 12
                body.text = (0 until msgs.length()).joinToString("\n") { i -> msgs.getJSONObject(i).let { m -> (m.optString("from").takeIf { f -> f.isNotEmpty() && f != who }?.let { "$it: " } ?: "") + m.optString("text") } }
                all.visibility = View.GONE
            }
            acts.addView(all)
        }
        acts.addView(action("Later", look.soft) { laterRow(c, acts, p) })
        acts.addView(action("Clear", look.soft) { clear(c, p, keys) })
        c.addView(acts)
        return c
    }

    private fun keysOf(p: JSONObject): List<String> {
        val out = ArrayList<String>()
        p.optJSONArray("keys")?.let { a -> for (i in 0 until a.length()) out.add(a.optString(i)) }
        p.optJSONObject("calls")?.optJSONArray("keys")?.let { a -> for (i in 0 until a.length()) out.add(a.optString(i)) }
        return out.distinct()
    }

    // ---- what can wait ----

    // Swiped sideways: put away like Clear, with the same short Undo.
    private fun swipeable(v: View, gone: (View) -> Unit): SwipeAway {
        lateinit var s: SwipeAway
        s = SwipeAway(act) { gone(s) }
        s.addView(v, FrameLayout.LayoutParams(-1, -2))
        return s
    }

    private fun waitKeys(w: JSONObject): List<String> = buildList {
        listOf("groups", "apps").forEach { k -> val a = w.getJSONArray(k); for (i in 0 until a.length()) addAll(keysOf(a.getJSONObject(i))) }
        val m = w.getJSONObject("mail").getJSONArray("keys"); for (i in 0 until m.length()) add(m.optString(i))
        val f = w.getJSONObject("codes").getJSONArray("fresh"); for (i in 0 until f.length()) add(f.getJSONObject(i).optString("key"))
    }

    // What can wait, as one card: swiped away it all goes; opened, each
    // item swipes away on its own.
    private fun waiting(w: JSONObject): View {
        val c = card(soft = true)
        val whole = swipeable(c) { v -> clear(v, JSONObject().put("who", "what can wait"), waitKeys(w), "Cleared what can wait") }
        val title = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        title.addView(text("CAN WAIT", 12f, look.soft).apply { letterSpacing = 0.08f }, LinearLayout.LayoutParams(0, -2, 1f))
        val more = text("Tap to see", 13f, look.soft)
        title.addView(more)
        c.addView(title)
        val rows = column(0, px(6f))
        val mail = w.getJSONObject("mail")
        val need = mail.getJSONArray("need")
        val mailKeys = mail.getJSONArray("keys")
        if (mailKeys.length() > 0) {
            val bits = buildList {
                if (need.length() > 0) add("${need.length()} need${if (need.length() == 1) "s" else ""} you: ${need.getJSONObject(0).optString("from")}")
                if (mail.optInt("receipts") > 0) add("${mail.optInt("receipts")} receipt${if (mail.optInt("receipts") > 1) "s" else ""}")
                if (mail.optInt("skipped") > 0) add("${mail.optInt("skipped")} skipped")
            }
            rows.addView(summary("Email", bits.joinToString(" · ")))
        }
        val groups = w.getJSONArray("groups")
        for (i in 0 until groups.length()) groups.getJSONObject(i).let { g -> rows.addView(summary(g.optString("who"), "${g.optInt("count")} message${if (g.optInt("count") == 1) "" else "s"}, none for you")) }
        val apps = w.getJSONArray("apps")
        if (apps.length() > 0) rows.addView(summary("Apps", (0 until apps.length()).map { apps.getJSONObject(it).optString("app") }.distinct().joinToString(", ")))
        val codes = w.getJSONObject("codes")
        val fresh = codes.getJSONArray("fresh")
        for (i in 0 until fresh.length()) fresh.getJSONObject(i).let { f -> rows.addView(summary("Code", "${f.optString("app")} code, still valid")) }
        if (codes.optInt("old") > 0) rows.addView(summary("Codes", "${codes.optInt("old")} old code${if (codes.optInt("old") > 1) "s" else ""} skipped"))
        c.addView(rows)
        // Opened: every item, a tap opens it, with Clear.
        c.setOnClickListener {
            if (more.tag == "open") return@setOnClickListener
            more.tag = "open"; more.text = ""
            whole.on = false
            rows.removeAllViews()
            fun item(name: String, sub: String, open: String?, keys: List<String>, pkg: String? = null) {
                val row = column(0, px(6f))
                row.addView(summary(name, sub))
                val a = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(-px(8f), 0, 0, 0) }
                if (open != null) tappable(row) { openIt(open) }
                a.addView(action("Clear", look.soft) { clear(row, JSONObject().put("pkg", "wait").put("who", name + sub), keys) })
                if (pkg != null) a.addView(action("Hide $name", look.soft) { hideApp(pkg, name) })
                row.addView(a)
                rows.addView(swipeable(row) { v -> clear(v, JSONObject().put("pkg", "wait").put("who", name + sub), keys, "Cleared $name") })
            }
            for (i in 0 until need.length()) need.getJSONObject(i).let { m -> item("Email", "${m.optString("from")}: ${m.optString("subject")}", m.optString("key"), listOf(m.optString("key"))) }
            if (mailKeys.length() > need.length()) item("Email", "Receipts and the rest", null, (0 until mailKeys.length()).map { mailKeys.optString(it) } - (0 until need.length()).map { need.getJSONObject(it).optString("key") }.toSet())
            for (i in 0 until groups.length()) groups.getJSONObject(i).let { g -> item(g.optString("who"), g.optString("last"), g.optString("open"), keysOf(g)) }
            for (i in 0 until apps.length()) apps.getJSONObject(i).let { g -> item(g.optString("app"), g.optString("last"), g.optString("open"), keysOf(g), g.optString("pkg")) }
            if (groups.length() > 0) rows.addView(action(if (names.isEmpty()) "Bring up groups that name you" else "Names you go by: ${names.joinToString(", ")}", look.accent) { namesSheet() }.apply { setPadding(0, px(10f), 0, px(4f)) })
            for (i in 0 until fresh.length()) fresh.getJSONObject(i).let { f -> item("Code", f.optString("app"), f.optString("key"), listOf(f.optString("key"))) }
        }
        return whole
    }

    private fun summary(name: String, sub: String) = TextView(act).apply {
        text = android.text.SpannableStringBuilder(name).apply {
            setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, 0)
            if (sub.isNotEmpty()) append(" · $sub")
        }
        textSize = 14f; setTextColor(look.ink); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
    }

    // ---- acting ----

    private fun openIt(key: String) {
        if (key.isEmpty()) return
        io.execute {
            val r = runCatching { Inbox.notes(act); Inbox.open(act, key) }
            act.main.post { if (r.isSuccess) close(now = true) else act.notice(r.exceptionOrNull()?.message ?: "Couldn't open it", null) }
        }
    }

    private fun press(p: JSONObject, words: Regex) {
        val keys = keysOf(p)
        io.execute {
            Inbox.notes(act)
            val done = keys.any { k -> runCatching { Inbox.press(k, words) }.getOrDefault(false) }
            act.main.post { if (done) close(now = true) else openIt(keys.firstOrNull() ?: "") }
        }
    }

    // Gone from the list now, from the phone in a few seconds unless Undo.
    private fun clear(view: View, p: JSONObject, keys: List<String>, said: String = "Cleared ${p.optString("who").split(" ").first().take(24)}") {
        hide(keys)
        redo()
        if (root != null) head.text = sentence(data)
        drop(view)
        var undone = false
        act.notice(said, "Undo" to { undone = true; unhide(keys); redo(fillPanel = true) })
        send(keys) { !undone }
    }

    // Slides a cleared item out (unless a swipe already did) and closes the
    // gap it leaves at once. A card inside a SwipeAway goes with its holder.
    private fun drop(item: View) {
        val v = (item.parent as? SwipeAway) ?: item
        val inner = (v as? SwipeAway)?.getChildAt(0) ?: v
        val gone = Runnable { (v.parent as? ViewGroup)?.removeView(v) }
        if (inner.alpha < 0.05f || inner.translationX != 0f && kotlin.math.abs(inner.translationX) >= v.width - 1) gone.run()
        else inner.animate().translationX(v.width.toFloat()).alpha(0f).setDuration(140).withEndAction(gone).start()
        // Even if the slide is cut short, the space never stays.
        v.postDelayed(gone, 220)
    }

    // After the few seconds of Undo; kept hidden until Android confirms.
    private fun send(keys: List<String>, still: () -> Boolean) = act.main.postDelayed({
        if (still()) { hide(keys); io.execute { runCatching { Inbox.clear(keys) } } }
    }, 5000)

    private fun clearAll() {
        val d = data
        val all = ArrayList<String>()
        visiblePeople(d).forEach { all += keysOf(it) }
        d.optJSONObject("wait")?.let { w ->
            listOf("groups", "apps").forEach { k -> val a = w.getJSONArray(k); for (i in 0 until a.length()) all += keysOf(a.getJSONObject(i)) }
            val m = w.getJSONObject("mail").getJSONArray("keys"); for (i in 0 until m.length()) all += m.optString(i)
            val f = w.getJSONObject("codes").getJSONArray("fresh"); for (i in 0 until f.length()) all += f.getJSONObject(i).optString("key")
        }
        hide(all)
        redo()
        list.removeAllViews()
        list.addView(text("All clear.", 15f, look.soft).apply { setPadding(px(10f), px(6f), 0, px(10f)) })
        head.text = "All caught up."
        var undone = false
        act.notice("Cleared everything", "Undo" to { undone = true; unhide(all); redo(fillPanel = true) })
        send(all) { !undone }
    }

    private fun laterRow(c: LinearLayout, acts: LinearLayout, p: JSONObject) {
        val i = c.indexOfChild(acts)
        val row = column(0, 0).apply { setPadding(px(52f), px(6f), 0, px(4f)) }
        row.addView(text("Bring it back", 13f, look.soft))
        val chips = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(6f), 0, 0) }
        later().forEach { (label, at) -> chips.addView(chip(label) {
            val keys = keysOf(p)
            hide(keys)
            io.execute { runCatching { Inbox.later(keys, at - System.currentTimeMillis()) } }
            redo()
            head.text = sentence(data)
            c.animate().alpha(0f).setDuration(160).withEndAction { (c.parent as? LinearLayout)?.removeView(c) }.start()
            act.notice("${p.optString("who").split(" ").first()} comes back ${if (label.startsWith("In")) "in an hour" else "at " + hm.format(Date(at))}", null)
        }) }
        row.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        c.removeView(acts)
        c.addView(row, i)
    }

    // In an hour, this evening (6 pm, or 3 hours from now if that's past), tomorrow 8:00.
    private fun later(): List<Pair<String, Long>> {
        val now = System.currentTimeMillis()
        val eve = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 18); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
        val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 8); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
        return buildList {
            add("In an hour" to now + 3_600_000L)
            if (eve - now > 2 * 3_600_000L) add("This evening" to eve)
            add("Tomorrow ${hm.format(Date(tomorrow))}" to tomorrow)
        }
    }

    // ---- reply: the person's own words, sent only on Send ----

    private fun replySheet(p: JSONObject, start: String) {
        val key = p.opt("reply") as? String ?: return
        val who = p.optString("who")
        val first = who.split(" ").first()
        val app = p.optString("app")
        val ring = appColour(p.optString("pkg"), false)
        val body = column(px(22f), px(18f))
        body.addView(text("Reply to $first", 20f, look.ink, true))
        val field = EditText(act).apply {
            setText(start); setSelection(start.length); hint = "Your message"; textSize = 16f; setTextColor(look.ink); setHintTextColor(look.soft)
            minLines = 2; maxLines = 5; gravity = Gravity.TOP or Gravity.START
            setPadding(px(14f), px(12f), px(14f), px(12f))
            background = GradientDrawable().apply { cornerRadius = act.dp(16f); setColor(Wash.alpha(look.ink, if (look.dark) 0.10f else 0.04f)); setStroke(px(1.5f), look.accent) }
        }
        val sug = p.optJSONArray("suggest") ?: JSONArray()
        if (sug.length() > 0) {
            val chips = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until sug.length()) chips.addView(chip(sug.optString(i)) { field.setText(sug.optString(i)); field.setSelection(field.text.length) })
            body.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(chips); setPadding(0, px(12f), 0, px(12f)) })
        }
        body.addView(field, LinearLayout.LayoutParams(-1, -2))
        val send = button("Send to $first on $app", true, ring) {}
        fun ready() { send.alpha = if (field.text.isBlank()) 0.4f else 1f }
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = ready()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        ready()
        send.setOnClickListener {
            val words = field.text.toString().trim()
            if (words.isEmpty()) return@setOnClickListener
            closeSheet()
            io.execute {
                val r = runCatching { Inbox.notes(act); Inbox.reply(act, key, words) }
                act.main.post {
                    if (r.isSuccess) act.notice("Sent to $first", null)
                    else act.notice(r.exceptionOrNull()?.message ?: "Couldn't send. Nothing went out.", "Open $app" to { openIt(p.optString("open")) })
                }
            }
        }
        body.addView(send, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14f) })
        body.addView(text("Nothing goes out until you tap Send.", 13f, look.soft).apply { gravity = Gravity.CENTER; setPadding(0, px(10f), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
        showSheet(body)
        field.requestFocus()
        field.postDelayed({ act.getSystemService(InputMethodManager::class.java).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }, 150)
    }

    // ---- sum up with the agent: shows exactly what goes, sends on a tap ----

    private fun sumUp() {
        val d = data
        val people = visiblePeople(d)
        val groups = d.optJSONObject("wait")?.optJSONArray("groups") ?: JSONArray()
        val picked = LinkedHashSet(people.map { it.optString("who") })
        val agent = act.agentName()
        val body = column(px(22f), px(18f))
        body.addView(text("Sum up with $agent", 20f, look.ink, true))
        body.addView(text("Only what you tick goes to $agent, once, when you tap Share. Boldly never sends it by itself.", 14f, look.soft).apply { setPadding(0, px(6f), 0, px(8f)); setLineSpacing(0f, 1.15f) })
        val preview = text("", 12.5f, look.ink).apply {
            typeface = Typeface.MONOSPACE; setLineSpacing(0f, 1.2f)
            setPadding(px(14f), px(12f), px(14f), px(12f))
            background = GradientDrawable().apply { cornerRadius = act.dp(14f); setColor(Wash.alpha(look.ink, if (look.dark) 0.12f else 0.05f)) }
        }
        val share = button("Share with $agent", true, agentColour()) {}
        fun redo() {
            val t = Catchup.shareText(withGroups(d, groups), picked)
            preview.text = t
            share.alpha = if (picked.isEmpty()) 0.4f else 1f
        }
        val ticks = column(0, 0)
        val names = people.map { it.optString("who") to describe(it) } + (0 until groups.length()).map { groups.getJSONObject(it).let { g -> g.optString("who") to "${g.optInt("count")} messages" } }
        names.forEach { (who, what) ->
            ticks.addView(CheckBox(act).apply {
                text = "$who · $what"; textSize = 15f; setTextColor(look.ink); isChecked = who in picked
                buttonTintList = android.content.res.ColorStateList.valueOf(look.accent)
                setOnCheckedChangeListener { _, on -> if (on) picked.add(who) else picked.remove(who); redo() }
            })
        }
        body.addView(ticks)
        body.addView(text("EXACTLY WHAT $agent GETS".uppercase(), 12f, look.soft).apply { letterSpacing = 0.08f; setPadding(0, px(10f), 0, px(6f)) })
        body.addView(ScrollView(act).apply { addView(preview) }, LinearLayout.LayoutParams(-1, px(150f)))
        share.setOnClickListener {
            if (picked.isEmpty()) return@setOnClickListener
            val t = preview.text.toString()
            closeSheet()
            act.askAgent(t, "Catch up")
        }
        body.addView(share, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14f) })
        body.addView(text("Not now", 15f, look.soft, true).apply { gravity = Gravity.CENTER; setPadding(0, px(12f), 0, px(2f)); setOnClickListener { closeSheet() } }, LinearLayout.LayoutParams(-1, -2))
        redo()
        showSheet(ScrollView(act).apply { addView(body) })
    }

    private fun withGroups(d: JSONObject, groups: JSONArray): JSONObject {
        val all = JSONArray()
        visiblePeople(d).forEach { all.put(it) }
        for (i in 0 until groups.length()) all.put(groups.getJSONObject(i))
        return JSONObject().put("people", all)
    }

    private fun describe(p: JSONObject) = buildList {
        if (p.optString("kind") != "call") add("${maxOf(1, p.optInt("count"))} message${if (p.optInt("count") > 1) "s" else ""}")
        if (p.has("calls")) add("missed calls")
    }.joinToString(", ")

    // ---- translate: handed to a translator app on the phone ----

    private fun foreign(s: String) = s.any { Character.UnicodeScript.of(it.code) !in setOf(Character.UnicodeScript.LATIN, Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED) && it.isLetter() }

    // Hands the words to a translator app on the phone (Android's text
    // actions). One that sends text back ("Replace") puts its translation
    // under the message; others show it themselves. With no translator app,
    // the agent, only on a tap.
    private fun translate(text: String) {
        val i = Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").putExtra(Intent.EXTRA_PROCESS_TEXT, text).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, false)
        val apps = act.packageManager.queryIntentActivities(i, 0)
        val best = apps.firstOrNull { it.loadLabel(act.packageManager).toString().contains("translat", ignoreCase = true) }
        translating = text
        @Suppress("DEPRECATION")
        when {
            best != null -> runCatching { act.startActivityForResult(Intent(i).setClassName(best.activityInfo.packageName, best.activityInfo.name), TRANSLATE) }
            apps.isNotEmpty() -> runCatching { act.startActivityForResult(Intent.createChooser(i, "Translate with"), TRANSLATE) }
            else -> { translating = null; act.notice("No translator app on this phone", "Ask ${act.agentName()}" to { translateSheet(text) }) }
        }
    }

    // Asking the agent instead: shows exactly what goes, sent only on a tap.
    private fun translateSheet(words: String) {
        val agent = act.agentName()
        val ask = "Translate this into English:\n$words"
        val body = column(px(22f), px(18f))
        body.addView(text("Translate with $agent", 20f, look.ink, true))
        body.addView(text("This goes to $agent, once, when you tap Share.", 14f, look.soft).apply { setPadding(0, px(6f), 0, px(8f)) })
        body.addView(text(ask, 13f, look.ink).apply {
            typeface = Typeface.MONOSPACE; setLineSpacing(0f, 1.2f)
            setPadding(px(14f), px(12f), px(14f), px(12f))
            background = GradientDrawable().apply { cornerRadius = act.dp(14f); setColor(Wash.alpha(look.ink, if (look.dark) 0.12f else 0.05f)) }
        })
        body.addView(button("Share with $agent", true, agentColour()) { closeSheet(); act.askAgent(ask, "Translate") }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14f) })
        body.addView(text("Not now", 15f, look.soft, true).apply { gravity = Gravity.CENTER; setPadding(0, px(12f), 0, px(2f)); setOnClickListener { closeSheet() } }, LinearLayout.LayoutParams(-1, -2))
        showSheet(body)
    }

    // What the translator app sent back, if anything.
    fun result(code: Int, ok: Boolean, data: Intent?): Boolean {
        if (code != TRANSLATE) return false
        val from = translating ?: return true
        translating = null
        val back = data?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim()
        if (ok && !back.isNullOrEmpty() && back != from) { translated[from] = back; if (root != null) fill() }
        return true
    }

    // ---- read aloud, only when asked ----

    private fun readAloud() {
        val t = tts
        if (t != null && t.isSpeaking) { t.stop(); return }
        val people = visiblePeople(data)
        val words = (listOfNotNull(brief?.let { it.hello + " " + it.says }, head.text.toString()) + people.take(4).mapNotNull { p -> p.optString("last").takeIf { it.isNotEmpty() && !foreign(it) }?.let { "${p.optString("who").split(" ").first()} says: $it" } }).joinToString(". ")
        if (t == null) tts = TextToSpeech(act) { s -> if (s == TextToSpeech.SUCCESS) tts?.speak(words, TextToSpeech.QUEUE_FLUSH, null, "catchup") }
        else t.speak(words, TextToSpeech.QUEUE_FLUSH, null, "catchup")
    }

    // ---- bottom sheets (Boldly's own, never Android's stock dialogs) ----

    private fun showSheet(content: View) {
        closeSheet()
        val c = FrameLayout(act).apply {
            background = GradientDrawable().apply { cornerRadii = floatArrayOf(act.dp(28f), act.dp(28f), act.dp(28f), act.dp(28f), 0f, 0f, 0f, 0f); setColor(look.card) }
            elevation = act.dp(16f); isClickable = true
            addView(content)
        }
        val r = FrameLayout(act).apply {
            setBackgroundColor(0x55101626); isClickable = true
            setOnClickListener { closeSheet() }
            addView(c, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            setOnApplyWindowInsetsListener { _, insets ->
                val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                c.translationY = -ime.toFloat()
                c.setPadding(0, 0, 0, if (ime > 0) 0 else bars.bottom)
                (c.layoutParams as FrameLayout.LayoutParams).topMargin = bars.top + px(24f)
                insets
            }
        }
        act.stage.addView(r, FrameLayout.LayoutParams(-1, -1))
        r.requestApplyInsets()
        c.translationY = act.dp(40f); r.alpha = 0f
        r.animate().alpha(1f).setDuration(180).start()
        c.animate().translationY(0f).setDuration(220).start()
        sheet = r
        act.backCallback(true)
    }

    private fun closeSheet(now: Boolean = false) {
        val v = sheet ?: return
        sheet = null
        act.currentFocus?.let { act.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0) }
        if (now) { v.animate().cancel(); act.stage.removeView(v); return }
        v.animate().alpha(0f).setDuration(150).withEndAction { act.stage.removeView(v) }.start()
    }

    // ---- small parts ----

    private fun column(h: Int, v: Int) = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(h, v, h, v) }

    // A tap opens; the press shows as the system's own ripple.
    private fun tappable(v: View, tap: () -> Unit) {
        val tv = android.util.TypedValue()
        act.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        v.foreground = act.getDrawable(tv.resourceId)
        v.setOnClickListener { tap() }
    }

    private fun card(soft: Boolean = false) = column(px(14f), px(12f)).apply {
        background = GradientDrawable().apply { cornerRadius = act.dp(20f); setColor(if (soft) Wash.alpha(look.card, 0.6f) else look.card) }
        setPadding(px(14f), px(14f), px(14f), px(6f))
    }

    private fun text(t: String, size: Float, colour: Int, medium: Boolean = false) = TextView(act).apply {
        text = t; textSize = size; setTextColor(colour)
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun action(label: String, colour: Int, strong: Boolean = false, tap: () -> Unit) = text(label, 13.5f, colour, strong).apply {
        setPadding(px(8f), px(10f), px(8f), px(10f)); minHeight = px(40f); gravity = Gravity.CENTER_VERTICAL
        setOnClickListener { tap() }
    }

    private fun chip(label: String, tap: () -> Unit) = text(label, 14f, look.ink).apply {
        setPadding(px(13f), px(8f), px(13f), px(8f))
        background = GradientDrawable().apply { cornerRadius = act.dp(18f); setColor(look.card); setStroke(px(1.5f), Wash.alpha(look.accent, 0.35f)) }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8f) }
        setOnClickListener { tap() }
    }

    private fun button(label: String, strong: Boolean, colour: Int = look.accent, tap: () -> Unit) = text(label, 16f, if (strong) Color.WHITE else colour, true).apply {
        gravity = Gravity.CENTER; setPadding(px(12f), px(15f), px(12f), px(15f)); minHeight = px(52f)
        background = GradientDrawable().apply { cornerRadius = act.dp(26f); setColor(if (strong) colour else Wash.alpha(colour, 0.15f)) }
        setOnClickListener { tap() }
    }

    private fun avatar(who: String, ring: Int, call: Boolean) = TextView(act).apply {
        text = if (call) "☎" else who.split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1).uppercase() }
        gravity = Gravity.CENTER; textSize = 14f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(if (look.dark) Wash.blend(ring, Color.WHITE, 0.45f) else Wash.blend(ring, Color.BLACK, 0.2f))
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Wash.alpha(ring, if (look.dark) 0.22f else 0.12f)); setStroke(px(2f), ring) }
    }

    private fun appColour(pkg: String, call: Boolean): Int = when {
        call -> 0xFFE0603A.toInt()
        pkg == "com.whatsapp" -> 0xFF25A366.toInt()
        pkg == "org.thoughtcrime.securesms" -> 0xFF3A76F0.toInt()
        pkg == "org.telegram.messenger" -> 0xFF2AABEE.toInt()
        pkg.contains("messaging") -> 0xFF1A73E8.toInt()
        pkg.contains("keet") -> 0xFF7B5CE6.toInt()
        else -> look.accent
    }

    private fun agentColour() = if (look.dark) 0xFFEE9A7C.toInt() else 0xFFB04A28.toInt()
}
