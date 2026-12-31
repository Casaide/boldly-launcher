package casa.cassidy.boldly

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.IdentityHashMap
import java.util.concurrent.Executors

// The Playground: capabilities as live blocks joined by moving strands, in
// the same routine format as Put together (call, if with then/else), so what
// it keeps is a routine like any other. Reads run for real as you build and
// show their answers; acts only say what they would do. The tray picks the
// next capability: what fits first, then one key per group, then A–Z; hold
// a group key for its ring.
class Playground(private val act: HomeActivity, private val ui: AbilityUi) {
    private val engine get() = act.engine
    private val look get() = act.setup.look
    private val work = Executors.newSingleThreadExecutor()

    private var steps = JSONArray()
    private var editing: String? = null
    private var start: JSONObject? = null
    private var sample = JSONObject()

    // Where the next capability goes: into this list, at this index.
    private var into = steps
    private var at = 0

    // What the last live run found, by step: did (a read's answer), held (what
    // an act would do), yes/no (which way an if went), pretend.
    private val live = IdentityHashMap<JSONObject, Pair<String, Any?>>()
    private val pretend = IdentityHashMap<JSONObject, Pair<String, Double>>()
    private var runs = 0
    // Undo: what the routine was before each change, newest last.
    private val history = ArrayList<Pair<String, String?>>()
    private var lastAdded: JSONObject? = null
    // The example it opened with, until it's changed or cleared.
    private var exampleShown = false
    // Changed since it was opened or kept: the draft is kept if it closes.
    private var dirty = false
    private var waitOk = false
    private val drafts get() = act.getSharedPreferences("boldly-playground", android.content.Context.MODE_PRIVATE)
    private fun saveDraft() {
        if (!dirty) { if (drafts.getString("file", "") == (editing ?: "")) drafts.edit().clear().apply(); return }
        drafts.edit().putString("steps", steps.toString()).putString("start", start?.toString()).putString("name", name.text.toString()).putString("file", editing ?: "").apply()
    }
    // Where the next one goes, and whether to bring it into view on the next refresh.
    private var hereView: View? = null
    private var follow = false
    private lateinit var undoButton: TextView
    private fun remember() { history += steps.toString() to start?.toString(); if (history.size > 40) history.removeAt(0); exampleShown = false; dirty = true }
    private fun startEmpty() {
        remember()
        steps = JSONArray(); into = steps; at = 0; lastAdded = null
        live.clear(); pretend.clear()
        name.setText("")
        changed()
    }
    private fun undo() {
        val (was, st) = history.removeLastOrNull() ?: return
        steps = JSONArray(was); start = st?.let(::JSONObject)
        into = steps; at = steps.length(); lastAdded = null; follow = true
        live.clear(); pretend.clear(); lastReal.clear()
        root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        changed()
    }

    // The tray: "" for suggestions and groups, a group id, or "az".
    private var mode = ""
    private var family = ""
    private var codeOn = false

    private lateinit var root: FrameLayout
    private lateinit var canvas: LinearLayout
    private lateinit var scroller: ScrollView
    private lateinit var tray: LinearLayout
    private lateinit var trayBody: FrameLayout
    private lateinit var trayLine: TextView
    private lateinit var name: EditText
    private lateinit var codeButton: TextView
    private lateinit var bottomBar: View
    // The first, calm screen shows until they start something.
    private var started = false
    private val welcome get() = steps.length() == 0 && !started && editing == null && !codeOn
    private var flow: ValueAnimator? = null
    private val strands = ArrayList<View>()

    private fun dp(v: Float) = act.dp(v)
    private fun px(v: Float) = act.dp(v).toInt()
    private val card get() = if (look.dark) look.card else Color.WHITE

    // Reads blue with an eye, acts warm with a bolt, flow grey with a diamond.
    private val readInk get() = if (look.dark) 0xFF8FB0FF.toInt() else 0xFF2F5FD0.toInt()
    private val actInk get() = if (look.dark) 0xFFFF8F5E.toInt() else 0xFFC24A1C.toInt()
    private val flowInk = 0xFF6A7590.toInt()
    private fun keyBack(t: String) = when (t) {
        "act" -> if (look.dark) Wash.blend(look.card, 0xFFE0603A.toInt(), 0.16f) else 0xFFFFF4EE.toInt()
        "flow" -> if (look.dark) Wash.blend(look.card, flowInk, 0.2f) else 0xFFF4F5F8.toInt()
        else -> card
    }
    private fun keyLine(t: String) = when (t) {
        "act" -> Wash.alpha(0xFFE0603A.toInt(), 0.38f)
        "flow" -> Wash.alpha(flowInk, 0.3f)
        else -> Wash.alpha(readInk, 0.22f)
    }

    fun open(from: JSONArray = JSONArray(), named: String = "", file: String? = null, starts: JSONObject? = null) {
        act.abilities.card.close(now = true)
        exampleShown = false
        // Unsaved work from last time, for this one (or for a new one), comes back.
        val d = drafts
        val back = d.contains("steps") && d.getString("file", "") == (file ?: "") && (file != null || from.length() == 0)
        var from = from; var named = named; var starts = starts
        if (back) {
            from = runCatching { JSONArray(d.getString("steps", "[]")) }.getOrDefault(from)
            named = d.getString("name", named) ?: named
            starts = d.getString("start", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        }
        dirty = back; waitOk = false; started = back
        steps = JSONArray(from.toString())
        editing = file
        start = starts?.takeIf { it.length() > 0 }
        sample = JSONObject()
        into = steps; at = steps.length()
        live.clear(); pretend.clear(); history.clear(); lastAdded = null
        mode = ""; family = ""; codeOn = false
        build(named)
        act.arrange.openSheet(root)
        changed()
        root.isFocusableInTouchMode = true; root.requestFocus()
    }

    // ---- The screen ------------------------------------------------------

    private fun build(named: String) {
        root = SwipeScrim(act) { close() }
        val page = FrameLayout(act).apply { isClickable = true; setBackgroundColor(look.paper) }
        act.wall?.let { w -> page.addView(ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(w) }, FrameLayout.LayoutParams(-1, -1)) }
        page.addView(View(act).apply { setBackgroundColor(Wash.alpha(look.paper, 0.72f)) }, FrameLayout.LayoutParams(-1, -1))
        val column = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(0, px(36f), 0, px(10f))
            setOnApplyWindowInsetsListener { v, ins -> v.setPadding(0, ins.getInsets(android.view.WindowInsets.Type.statusBars()).top + px(10f), 0, px(10f)); ins }
        }
        column.addView(header(named))
        canvas = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14f), px(8f), px(14f), px(24f)) }
        scroller = Glide(act).apply { isVerticalScrollBarEnabled = false; addView(canvas) }
        column.addView(scroller, LinearLayout.LayoutParams(-1, 0, 1f))
        tray = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12f), px(12f), px(12f), px(12f))
            background = GradientDrawable().apply { cornerRadius = dp(24f); setColor(Wash.alpha(card, 0.94f)) }
            elevation = dp(3f)
        }
        trayLine = text("", 12f, look.soft)
        tray.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(4f), 0, px(4f), px(8f))
            addView(trayLine.apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TierMark(act, look.dark, "read")); addView(text(" checks  ", 11f, look.soft))
            addView(TierMark(act, look.dark, "act")); addView(text(" does", 11f, look.soft))
        })
        // Every state of the tray is this tall, so nothing above it moves.
        trayBody = FrameLayout(act)
        tray.addView(trayBody, LinearLayout.LayoutParams(-1, px(216f)))
        column.addView(tray, LinearLayout.LayoutParams(-1, -2).apply { setMargins(px(10f), px(4f), px(10f), 0) })
        bottomBar = bottom()
        column.addView(bottomBar)
        page.addView(column, FrameLayout.LayoutParams(-1, -1))
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = startFlow()
            override fun onViewDetachedFromWindow(v: View) { flow?.cancel(); flow = null; saveDraft() }
        })
    }

    private fun close() { act.arrange.closeFolder() }

    private fun header(named: String) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(6f), 0, px(12f), px(4f))
        addView(ImageView(act).apply {
            setImageDrawable(act.getDrawable(R.drawable.g_left)?.mutate()?.apply { setTint(look.ink) })
            contentDescription = "Back"
            setPadding(px(10f), px(12f), px(10f), px(12f))
            setOnClickListener { close() }
        }, LinearLayout.LayoutParams(px(44f), px(48f)))
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(text("PLAYGROUND", 11f, look.accent, bold = true).apply { letterSpacing = 0.14f })
            name = EditText(act).apply {
                hint = "Name it"; setText(named); textSize = 20f; isSingleLine = true; setSelectAllOnFocus(true)
                imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                setOnEditorActionListener { _, _, _ -> hideKeys(); true }
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                    override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                    override fun afterTextChanged(e: android.text.Editable?) { if (hasFocus()) dirty = true }
                })
                setTextColor(look.ink); setHintTextColor(look.soft); background = null; setPadding(0, 0, 0, 0)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
            addView(name)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        codeButton = text("Code", 14f, look.ink, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(px(16f), 0, px(16f), 0)
            setOnClickListener { codeOn = !codeOn; refresh() }
        }
        undoButton = text("Undo", 14f, look.ink, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(px(14f), 0, px(14f), 0)
            contentDescription = "Undo the last change"
            setOnClickListener { undo() }
        }
        addView(undoButton, LinearLayout.LayoutParams(-2, px(38f)).apply { marginEnd = px(8f) })
        addView(codeButton, LinearLayout.LayoutParams(-2, px(38f)))
    }

    private fun bottom() = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(px(10f), px(10f), px(10f), px(14f))
        addView(button("Try it", false) { tryIt() }, LinearLayout.LayoutParams(0, px(52f), 1f).apply { marginEnd = px(10f) })
        addView(button("Keep it", true) { keep() }, LinearLayout.LayoutParams(0, px(52f), 1.4f))
    }

    private fun refresh(tray: Boolean = true) {
        strands.clear(); stateViews.clear(); ifViews.clear(); hereView = null
        canvas.removeAllViews()
        codeButton.background = GradientDrawable().apply { cornerRadius = dp(19f); if (codeOn) setColor(look.ink) else { setColor(card); setStroke(px(1f), Wash.alpha(look.ink, 0.16f)) } }
        codeButton.setTextColor(if (codeOn) look.paper else look.ink)
        undoButton.visibility = if (history.isEmpty() || codeOn) View.GONE else View.VISIBLE
        val calm = welcome
        this@Playground.tray.visibility = if (calm) View.GONE else View.VISIBLE
        bottomBar.visibility = if (calm) View.GONE else View.VISIBLE
        codeButton.visibility = if (calm) View.GONE else View.VISIBLE
        undoButton.background = GradientDrawable().apply { cornerRadius = dp(19f); setColor(card); setStroke(px(1f), Wash.alpha(look.ink, 0.16f)) }
        if (codeOn) {
            val r = JSONObject().put("title", name.text.toString().ifEmpty { "Mine" }).apply { start?.let { put("start", it) } }.put("steps", steps)
            canvas.addView(text("THE SAME, AS WRITTEN", 11f, look.accent, bold = true).apply { letterSpacing = 0.14f; setPadding(px(4f), px(6f), 0, px(8f)) })
            canvas.addView(act.code.view(Syntax.lines(runCatching { RoutineText.line(engine.syntax, r) }.getOrDefault("")), routine = true))
            canvas.addView(text("The blocks and the text are the same routine.", 12f, look.soft).apply { setPadding(px(4f), px(10f), 0, 0) })
        } else {
            if (dirty && history.isEmpty()) canvas.addView(draftBar())
            if (calm) canvas.addView(text("Make your phone do something", 26f, look.ink, bold = true).apply { setPadding(px(6f), px(18f), px(6f), px(6f)) })
            if (calm) canvas.addView(text("Join small blocks: check something, then do something. Try it as often as you like. Nothing changes until you keep it.", 15f, look.soft).apply { setPadding(px(6f), 0, px(6f), px(14f)); setLineSpacing(0f, 1.15f) })
            if (!calm) canvas.addView(startBlock())
            if (!calm) canvas.addView(column(steps, root = true))
            if (calm) {
                // Unsaved changes to one of yours are waiting: say so here too.
                drafts.getString("file", "")?.takeIf { it.isNotEmpty() && it != editing && drafts.contains("steps") }?.let { f ->
                    canvas.addView(text("Unsaved changes to “${engine.routine(f)?.optString("title", f) ?: f}” are waiting. Tap to open them.", 14f, look.accent, bold = true).apply {
                        setPadding(px(16f), px(12f), px(16f), px(12f))
                        background = GradientDrawable().apply { cornerRadius = dp(18f); setStroke(px(1.5f), Wash.alpha(look.accent, 0.5f)) }
                        setOnClickListener { ui.playEdit(f) }
                    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10f) })
                }
                examples().forEach { (t, make) -> canvas.addView(exampleCard(t, make), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10f) }) }
                canvas.addView(text("Start from scratch", 16f, if (look.dark) look.paper else Color.WHITE, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply { cornerRadius = dp(26f); setColor(look.accent) }
                    setOnClickListener { started = true; refresh() }
                }, LinearLayout.LayoutParams(-1, px(52f)).apply { topMargin = px(16f) })
                val mine = engine.routines().toList().take(4)
                if (mine.isNotEmpty() && editing == null) {
                    canvas.addView(text("OR CHANGE ONE OF YOURS", 10.5f, look.accent, bold = true).apply { letterSpacing = 0.1f; setPadding(px(6f), px(18f), 0, px(2f)) })
                    mine.forEach { (n, r) -> canvas.addView(text(r.optString("title", n), 15f, look.ink, bold = true).apply {
                        setPadding(px(16f), px(12f), px(16f), px(12f))
                        background = GradientDrawable().apply { cornerRadius = dp(18f); setColor(card) }
                        setOnClickListener { ui.playEdit(n) }
                    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8f) }) }
                }
            }
        }
        if (tray) fillTray()
        if (follow) { follow = false; hereView?.let(::bringIntoView) }
    }

    // ---- Blocks ------------------------------------------------------------

    // Shown when unsaved work came back from last time.
    private fun draftBar() = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(px(14f), px(4f), px(6f), px(10f))
        addView(text("Your unsaved changes are back.", 13f, look.soft), LinearLayout.LayoutParams(0, -2, 1f))
        addView(text("Throw them away", 13f, look.accent, bold = true).apply {
            gravity = Gravity.CENTER; setPadding(px(12f), 0, px(12f), 0)
            setOnClickListener {
                drafts.edit().clear().apply(); dirty = false
                val file = editing; val r = file?.let(engine::routine)
                steps = r?.optJSONArray("steps")?.let { JSONArray(it.toString()) } ?: JSONArray()
                start = r?.optJSONObject("start"); name.setText(r?.optString("title", file) ?: "")
                into = steps; at = steps.length(); live.clear(); pretend.clear(); history.clear(); lastAdded = null
                changed()
            }
        }, LinearLayout.LayoutParams(-2, px(34f)))
    }

    // On an empty page: ready-made starts to tap and change.
    private fun exampleCard(title: String, make: () -> JSONArray) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(16f), px(12f), px(16f), px(12f))
        background = GradientDrawable().apply { cornerRadius = dp(20f); setColor(Wash.alpha(look.accent, if (look.dark) 0.16f else 0.08f)); setStroke(px(1f), Wash.alpha(look.accent, 0.3f)) }
        addView(text("START FROM AN EXAMPLE", 10.5f, look.accent, bold = true).apply { letterSpacing = 0.1f })
        addView(text(title, 15f, look.ink, bold = true).apply { setPadding(0, px(3f), 0, 0) })
        setOnClickListener { started = true; remember(); steps = make(); into = steps; at = steps.length(); exampleShown = true; name.setText(title); if (title.contains("battery")) start = JSONObject().put("every", "30m"); follow = true; changed() }
    }

    private fun startBlock(): View = shell(selected = false).apply {
        val st = When.of(JSONObject().put("start", start))
        val words = st?.let { s -> if (s.kind == "when") Events.of(s.event)?.title ?: s.event else When.words(s, Starts::eventTitle).replaceFirstChar { it.uppercase() } }
        addView(ui.icon(if (st == null) "spark" else "timer", false, 38f, flowInk))
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(12f), 0, 0, 0)
            addView(text(if (words == null) "When you tap it" else words, 15f, look.ink, bold = true))
            addView(text(if (words == null) "Tap to make it start by itself" else "Starts by itself · tap to change", 12f, look.soft))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener { StartPicker(act, ui).open { p -> remember(); start = p.start; sample = p.sample; changed() } }
    }

    // One list of steps, joined by a strand. The root list ends with where
    // the next one goes, when that's the end.
    private fun column(list: JSONArray, root: Boolean): View {
        val col = Strands(act).apply { orientation = LinearLayout.VERTICAL }
        strands += col
        val items = list.objects()
        items.forEachIndexed { i, s ->
            // A question and the check on its answer are one block.
            if (asks(s, items.getOrNull(i + 1))) return@forEachIndexed
            val read = items.getOrNull(i - 1)?.takeIf { asks(it, s) }
            col.addView(if (s.has("if")) ifBlock(s, list, i, read) else stepBlock(s, list, i, narrow = !root), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(if (root || i > 0) 18f else 8f) })
        }
        if (into === list && at == list.length()) col.addView(gap().also { hereView = it }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(if (root || list.length() > 0) 18f else 8f) })
        else if (list.length() == 0 || root) col.addView(gap(false, list), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8f) })
        return col
    }

    // Scrolls the canvas just enough to show where the next one goes.
    private fun bringIntoView(v: View) = scroller.post {
        val r = android.graphics.Rect(); v.getDrawingRect(r)
        runCatching { canvas.offsetDescendantRectToMyCoords(v, r) }.onFailure { return@post }
        val top = scroller.scrollY; val h = scroller.height
        when {
            r.bottom + px(16f) > top + h -> scroller.smoothScrollTo(0, r.bottom + px(16f) - h)
            r.top < top -> scroller.smoothScrollTo(0, maxOf(0, r.top - px(80f)))
        }
    }

    // Whether step b is an if on read a's answer, straight after it.
    private fun asks(a: JSONObject?, b: JSONObject?): Boolean {
        val as_ = a?.optString("as")?.takeIf { it.isNotEmpty() } ?: return false
        return b?.optJSONObject("if")?.optString("value")?.startsWith("\$$as_.") == true
    }

    // Where the next capability goes: a dashed outline, or a quiet + to move it here.
    private fun gap(here: Boolean = true, list: JSONArray? = null) = text(if (here) "Next goes here" else "+", 13f, if (here) look.accent else look.soft, bold = here).apply {
        gravity = Gravity.CENTER
        minHeight = px(44f)
        background = GradientDrawable().apply { cornerRadius = dp(18f); setStroke(px(1.5f), Wash.alpha(look.accent, if (here) 0.6f else 0.2f), dp(6f), dp(5f)) }
        if (!here && list != null) setOnClickListener { into = list; at = list.length(); refresh() }
    }

    private fun shell(selected: Boolean, back: Int = card) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(12f), px(12f), px(12f), px(12f))
        background = GradientDrawable().apply { cornerRadius = dp(22f); setColor(back); if (selected) setStroke(px(2f), look.accent) }
        elevation = dp(2f)
    }

    private fun stepBlock(s: JSONObject, list: JSONArray, i: Int, narrow: Boolean = false): View {
        val call = s.optString("call")
        val v = engine.verb(call)
        val routine = s.has("run")
        val g = if (v != null) engine.groupOf(v.entity) else engine.groups[0]
        val colour = Color.parseColor(g.colour)
        val tier = if (routine) "act" else if (v?.reads == true) "read" else "act"
        val found = live[s]
        val chosen = into === list && at == i + 1
        val outer = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val head = shell(chosen, if (tier == "act" && found?.first == "held") keyBack("act") else card)
        head.addView(ui.icon(if (routine) engine.routine(s.optString("run"))?.let(engine::glyphOf) ?: "routine" else v?.glyph ?: "spark", routine, 40f, colour))
        val words = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12f), 0, 0, 0) }
        words.addView(text(s.optString("title").ifEmpty { v?.title ?: engine.title(s.optString("run")) }.replace(Regex("\\$\\{\\w+_says\\}"), "what it found"), 15f, look.ink, bold = true))
        val state = stateText(s)
        words.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(2f), 0, 0)
            addView(TierMark(act, look.dark, tier))
            addView(text(" " + (if (routine) "one of yours" else if (call == "time.wait") "waits" else if (tier == "read") "checks" else "does"), 12f, if (tier == "read") readInk else actInk, bold = true))
            if (!narrow) addView(text(" · $state", 12f, look.soft).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; stateViews[s] = this }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        if (narrow) words.addView(text(state.replaceFirstChar { it.uppercase() }, 12f, look.soft).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; stateViews[s] = this; tag = "own" })
        head.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        takeAway(head, s, list)
        head.setOnClickListener { stepMenu(s, list) }
        head.setOnLongClickListener { it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); stepMenu(s, list); true }
        outer.addView(head)
        // A read's number can be pretended, to see what the rest would do.
        pretendable(s)?.let { (field, real) -> outer.addView(pretendBar(s, field, real, colour)) }
        return outer
    }

    // What a step did on the last live run, in a few words.
    private fun stateText(s: JSONObject): String {
        val found = live[s]
        val call = s.optString("call")
        return when (found?.first) {
            "did" -> engine.verb(call)?.says(found.second) ?: ui.say(call, found.second)
            "pretend" -> found.second.toString()
            "needs" -> "needs your OK: tap Try it"
            "held" -> "would " + found.second.toString().replaceFirstChar { it.lowercase() }
            else -> if (runs > 0) "won't run now" else "Try it to see"
        }
    }

    // The views a live run changes, so a drag can update them in place.
    private val stateViews = IdentityHashMap<JSONObject, TextView>()
    private class IfViews(val strands: View, val now: TextView, val then: TextView, val otherwise: TextView, val read: JSONObject?) { var lit = -1 }
    private val ifViews = IdentityHashMap<JSONObject, IfViews>()
    private var dragging = false

    private fun paintLive() {
        stateViews.forEach { (s, tv) -> tv.text = if (tv.tag == "own") stateText(s).replaceFirstChar { it.uppercase() } else " · ${stateText(s)}" }
        ifViews.forEach { (s, v) ->
            val way = wayOf(s, v.read)
            v.now.text = nowWords(way, v.read)
            v.then.setTextColor(if (way == "yes") look.accent else look.soft)
            v.otherwise.setTextColor(if (way == "no") look.accent else look.soft)
            (v.strands as? Branches)?.lit = when (way) { "yes" -> 0; "no" -> 1; else -> -1 }
            v.strands.invalidate()
        }
    }

    // The number field of a read an if looks at (or its first number), with
    // its real value; null when there's nothing to pretend with.
    private fun pretendable(s: JSONObject): Pair<String, Double>? {
        val as_ = s.optString("as").ifEmpty { return null }
        val value = (live[s]?.takeIf { it.first == "did" }?.second ?: lastReal[s]) as? JSONObject ?: return null
        val used = refs(steps).filter { it.startsWith("$as_.") }.map { it.substringAfter('.').substringBefore('.') }
        val key = (used + value.keys().asSequence().toList()).firstOrNull { (value.opt(it) as? Number) != null } ?: return null
        return key to (value.opt(key) as Number).toDouble()
    }
    private val lastReal = IdentityHashMap<JSONObject, Any?>()

    private fun pretendBar(s: JSONObject, field: String, real: Double, colour: Int) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(px(14f), px(4f), px(6f), 0)
        val on = pretend[s]
        val pct = field.contains("percent") || field == "level" || engine.verb(s.optString("call"))?.fields?.get(field)?.optString("kind") == "percent"
        val unit = if (pct) "%" else ""
        val max = if (pct) 100 else maxOf(100, (real * 2).toInt())
        val label = text(if (on != null) "WHAT IF ${fmt(on.second)}$unit" else "WHAT IF…", 11f, Wash.blend(colour, look.ink, 0.35f), bold = true).apply { letterSpacing = 0.06f; minWidth = px(84f) }
        addView(label)
        addView(SeekBar(act).apply {
            this.max = max
            progress = (on?.second ?: real).toInt().coerceIn(0, max)
            progressTintList = android.content.res.ColorStateList.valueOf(colour)
            thumbTintList = android.content.res.ColorStateList.valueOf(colour)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar, p: Int, user: Boolean) {
                    if (!user) return
                    pretend[s] = field to p.toDouble()
                    label.text = "WHAT IF $p$unit"
                    later()
                }
                override fun onStartTrackingTouch(b: SeekBar) { dragging = true; b.parent?.requestDisallowInterceptTouchEvent(true) }
                override fun onStopTrackingTouch(b: SeekBar) { dragging = false; refresh(); later() }
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (on != null) addView(text("Real", 12f, look.accent, bold = true).apply {
            setPadding(px(10f), px(8f), px(4f), px(8f))
            setOnClickListener { pretend.remove(s); changed(keepTray = true) }
        })
    }

    // Under an if: what it found now and which way that goes.
    private fun wayOf(s: JSONObject, read: JSONObject?): String? = if (read != null && live[read]?.first == "needs") null else live[s]?.first

    private fun nowWords(way: String?, read: JSONObject?): String {
        if (read != null && live[read]?.first == "needs") return " needs your OK: tap Try it"
        val found = read?.let { live[it] }?.takeIf { it.first == "did" || it.first == "pretend" }?.let { stateText(read) }
        val goes = when (way) { "yes" -> "Then runs now"; "no" -> "Otherwise runs now"; else -> null }
        return " " + listOfNotNull(found, goes).joinToString(" · ").ifEmpty { if (runs > 0) "checks" else "…" }
    }

    private fun ifBlock(s: JSONObject, list: JSONArray, i: Int, read: JSONObject? = null): View {
        val outer = Branches(act).apply { orientation = LinearLayout.VERTICAL }
        strands += outer
        var nowView: TextView? = null
        val labels = ArrayList<TextView>()
        val way = wayOf(s, read)
        val head = shell(false)
        val rv = read?.let { engine.verb(it.optString("call")) }
        if (rv != null) head.addView(ui.icon(rv.glyph, false, 40f, Color.parseColor(engine.groupOf(rv.entity).colour)))
        else head.addView(ui.icon("if", false, 40f, flowInk))
        head.addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(12f), 0, 0, 0)
            addView(text(condWords(s.getJSONObject("if")), 15f, look.ink, bold = true))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(2f), 0, 0)
                addView(TierMark(act, look.dark, if (rv != null) "read" else "flow"))
                addView(text(nowWords(way, read), 12f, look.soft).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }.also { nowView = it }, LinearLayout.LayoutParams(0, -2, 1f))
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        head.setOnClickListener { stepMenu(s, list, read) }
        head.setOnLongClickListener { it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); stepMenu(s, list, read); true }
        takeAway(head, s, list, read)
        outer.addView(head)
        read?.let { rd -> pretendable(rd)?.let { (field, real) -> outer.addView(pretendBar(rd, field, real, rv?.let { Color.parseColor(engine.groupOf(it.entity).colour) } ?: flowInk)) } }
        if (!s.has("else")) s.put("else", JSONArray())
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("then" to "THEN", "else" to "OTHERWISE").forEachIndexed { k, (key, label) ->
            val branch = s.optJSONArray(key) ?: JSONArray().also { s.put(key, it) }
            val lit = (way == "yes" && key == "then") || (way == "no" && key == "else")
            row.addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(label, 11f, if (lit) look.accent else look.soft, bold = true).also { labels += it }.apply {
                    letterSpacing = 0.1f; setPadding(px(6f), px(26f), 0, 0)
                    setOnClickListener { into = branch; at = branch.length(); refresh() }
                })
                addView(column(branch, root = false))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (k == 0) marginEnd = px(8f) })
        }
        outer.lit = when (way) { "yes" -> 0; "no" -> 1; else -> -1 }
        outer.addView(row)
        ifViews[s] = IfViews(outer, nowView!!, labels[0], labels[1], read)
        return outer
    }

    // Takes a step away (with the question it checks, when they're one block).
    private fun remove(s: JSONObject, list: JSONArray, read: JSONObject? = null, sure: Boolean = false) {
        val under = (s.optJSONArray("then")?.length() ?: 0) + (s.optJSONArray("else")?.length() ?: 0)
        if (!sure && under > 0) {
            act.ask.confirm("Take away “${s.optString("title")}”?", "The $under step${if (under == 1) "" else "s"} under Then and Otherwise go too. Undo brings them back.", "Take them away") { remove(s, list, read, sure = true) }
            return
        }
        remember()
        listOfNotNull(s, read).forEach { x ->
            val idx = list.objects().indexOf(x); if (idx < 0) return@forEach
            list.remove(idx); if (into === list && at > idx) at--
            if (contains(x, into)) { into = steps; at = steps.length() }
            pretend.remove(x)
        }
        if (lastAdded === s || lastAdded === read) lastAdded = null
        changed()
    }

    // The block just added carries a × to take it straight back out.
    private fun takeAway(head: LinearLayout, s: JSONObject, list: JSONArray, read: JSONObject? = null) {
        if (lastAdded !== s && (read == null || lastAdded !== read)) return
        head.addView(text("×", 22f, look.soft).apply {
            gravity = Gravity.CENTER; contentDescription = "Take it away"
            setOnClickListener { remove(s, list, read) }
        }, LinearLayout.LayoutParams(px(40f), px(40f)))
    }

    private fun stepMenu(s: JSONObject, list: JSONArray, read: JSONObject? = null) {
        val v = engine.verb(s.optString("call"))
        val items = listOfNotNull(
            if (v != null && v.params.isNotEmpty()) "Change its settings" else null,
            if (s.has("if")) "Change the check" else null,
            "Add the next one after this",
            "Take it away",
        )
        act.ask.pick(s.optString("title").ifEmpty { v?.title ?: "This step" }, items) { k ->
            when (items[k]) {
                "Take it away" -> remove(s, list, read)
                "Change its settings" -> settings(v!!, s.optJSONObject("with") ?: JSONObject()) { p -> remember(); s.put("with", p).put("title", v.would(p)); changed() }
                "Change the check" -> editCond(s)
                "Add the next one after this" -> { into = list; at = list.objects().indexOf(s) + 1; follow = true; refresh() }
            }
        }
    }

    // Asks for a capability's settings. Tell me offers what earlier steps
    // found; nothing is kept with a needed setting left empty.
    private fun settings(v: Verb, given: JSONObject, done: (JSONObject) -> Unit) {
        val finish: (JSONObject) -> Unit = { p ->
            val missing = v.params.keys.filter { !it.endsWith("?") && p.opt(it).let { x -> x == null || x == JSONObject.NULL || x.toString().isBlank() } }
            if (missing.isEmpty()) done(p) else { act.notice("${v.title} needs ${missing.joinToString(" and ") { it.removeSuffix("?") }}", null); act.main.post { ui.ask(v.title, v.params.filterKeys { it in missing }, p) { q -> done(q) } } }
        }
        if (v.name == "notice.tell" && given.length() == 0) {
            val found = readsBefore().reversed()
            if (found.isNotEmpty()) {
                val opts = found.map { "Tell me what “${it.optString("title")}” found" } + "Write my own…"
                act.ask.pick("Tell me", opts) { k ->
                    if (k < found.size) finish(tellWhat(found[k])) else ui.ask(v.title, v.params.filterKeys { it == "title" }, JSONObject(), done = finish)
                }
                return
            }
        }
        val shown = if (v.name == "notice.tell") v.params.filterKeys { it == "title" } else v.params
        ui.ask(v.title, shown, given, change = given.length() > 0, done = finish)
    }

    // A notice that says what a read found, filled in when it runs.
    private fun tellWhat(r: JSONObject): JSONObject {
        val v = engine.verb(r.optString("call"))
        val head = r.optString("title").ifEmpty { v?.title ?: "Found" }
        return JSONObject().put("title", "$head: ${'$'}{${r.optString("as")}_says}")
    }

    // ---- Conditions ----------------------------------------------------------

    private class Check(val label: String, val cond: JSONObject)

    // What to check about a read's answer: from its fields where it says, else
    // from the answer itself (numbers: below now; yes/no: yes or no).
    private fun checks(s: JSONObject): List<Check> {
        val as_ = s.optString("as").ifEmpty { return emptyList() }
        val v = engine.verb(s.optString("call"))
        val out = ArrayList<Check>()
        v?.fields?.forEach { (k, f) ->
            val ref = "\$$as_.$k"
            when (f.optString("kind")) {
                "bool" -> { out += Check("If ${v.noun} ${f.optString("yes")}", cond(ref, "==", true)); out += Check("If ${v.noun} ${f.optString("no")}", cond(ref, "==", false)) }
                "percent" -> { out += Check("If ${f.optString("name", v.noun)} is below 20%", cond(ref, "<", 20)); out += Check("If ${f.optString("name", v.noun)} is above 80%", cond(ref, ">", 80)) }
                "number" -> out += Check("If ${f.optString("name", k)} is below 10", cond(ref, "<", 10))
            }
        }
        if (out.isEmpty()) (lastReal[s] as? JSONObject)?.let { o ->
            o.keys().asSequence().take(8).forEach { k ->
                when (val x = o.opt(k)) {
                    is Boolean -> out += Check("If $k is ${if (x) "yes" else "no"}", cond("\$$as_.$k", "==", x))
                    is Number -> out += Check("If $k is below ${fmt(x.toDouble())}", cond("\$$as_.$k", "<", x))
                }
            }
        }
        return out
    }
    private fun cond(ref: String, op: String, than: Any) = JSONObject().put("value", ref).put("op", op).put("than", than)

    private fun condWords(c: JSONObject): String {
        val ref = c.optString("value").removePrefix("$")
        val (as_, k) = ref.substringBefore('.') to ref.substringAfter('.', "")
        val v = find(steps) { it.optString("as") == as_ }?.let { engine.verb(it.optString("call")) }
        val f = v?.fields?.get(k)
        val than = c.opt("than")
        return when {
            f?.optString("kind") == "bool" && c.optString("op") == "==" -> "If ${v.noun} ${if (than == true) f.optString("yes") else f.optString("no")}"
            f?.optString("kind") == "percent" -> "If ${f.optString("name", v.noun)} is ${opWords(c.optString("op"))} $than%"
            f != null -> "If ${f.optString("name", k)} is ${opWords(c.optString("op"))} $than"
            else -> "If $k ${opWords(c.optString("op"))} ${than ?: ""}".trim()
        }
    }
    private fun opWords(op: String) = mapOf("<" to "below", "<=" to "at most", ">" to "above", ">=" to "at least", "==" to "is", "!=" to "isn't", "empty" to "is empty", "notEmpty" to "has something")[op] ?: op

    private fun editCond(s: JSONObject) {
        val c = s.getJSONObject("if")
        val read = find(steps) { it.optString("as") == c.optString("value").removePrefix("$").substringBefore('.') } ?: return
        val options = checks(read)
        act.ask.pick("Check", options.map { it.label } + "Choose a number…") { k ->
            if (k < options.size) { remember(); s.put("if", options[k].cond).put("title", options[k].label); changed() }
            else ui.ask("Below what?", mapOf("level" to "int & >=0"), JSONObject().put("level", c.optInt("than", 10)), change = true) { p ->
                remember(); c.put("op", "<").put("than", p.optInt("level")); s.put("title", condWords(c)); changed()
            }
        }
    }

    // If…: on the nearest read before where it goes, or a read picked first.
    private fun addIf() {
        val before = readsBefore()
        val read = before.lastOrNull { checks(it).isNotEmpty() }
        if (read != null) {
            val options = checks(read)
            act.ask.pick("If…", options.map { it.label }) { k -> insert(JSONObject().put("if", options[k].cond).put("title", options[k].label).put("then", JSONArray()).put("else", JSONArray()), into = true) }
            return
        }
        val reads = engine.verbs.filter { it.reads && it.fields.isNotEmpty() && it.params.isEmpty() }
        act.ask.pick("If what?", reads.map { it.title }, "Pick something to check first") { k ->
            val v = reads[k]
            val st = JSONObject().put("call", v.name).put("with", JSONObject()).put("title", v.title).put("as", nameFor(v))
            remember()
            insert(st, keep = true)
            val options = checks(st)
            if (options.isNotEmpty()) insert(JSONObject().put("if", options[0].cond).put("title", options[0].label).put("then", JSONArray()).put("else", JSONArray()), into = true, keep = true)
            lastAdded = st; refresh()
        }
    }

    private fun examples(): List<Pair<String, () -> JSONArray>> = listOfNotNull(
        engine.verb("torch.get")?.let { "Turn the torch off if it's on" to { exampleTorch(it) } },
        engine.verb("battery.get")?.let { "Tell me when the battery is low" to { exampleBattery(it) } },
    )

    private fun exampleTorch(get: Verb): JSONArray {
        val st = stepOf(get, JSONObject())
        val check = checks(st).first()
        val off = engine.verb("torch.off")?.let { stepOf(it, JSONObject()) }
        return JSONArray().put(st).put(JSONObject().put("if", check.cond).put("title", check.label).put("then", JSONArray().apply { off?.let(::put) }).put("else", JSONArray()))
    }

    private fun exampleBattery(get: Verb): JSONArray {
        val st = stepOf(get, JSONObject())
        val check = checks(st).first()
        val tell = engine.verb("notice.tell")?.let { stepOf(it, JSONObject().put("title", "Time to charge")) }
        return JSONArray().put(st).put(JSONObject().put("if", check.cond).put("title", check.label).put("then", JSONArray().apply { tell?.let(::put) }).put("else", JSONArray()))
    }

    // ---- Adding --------------------------------------------------------------

    private fun choose(v: Verb) {
        if (v.reads && v.params.isEmpty() && v.fields.values.any { it.optString("kind") == "bool" }) {
            val st = stepOf(v, JSONObject())
            val check = checks(st).first()
            remember()
            insert(st, keep = true)
            insert(JSONObject().put("if", check.cond).put("title", check.label).put("then", JSONArray()).put("else", JSONArray()), into = true, keep = true)
            lastAdded = st; follow = true
            refresh()
            return
        }
        if (v.params.isEmpty()) { insert(stepOf(v, JSONObject())); return }
        settings(v, JSONObject()) { p -> insert(stepOf(v, p)) }
    }
    private fun stepOf(v: Verb, p: JSONObject) = JSONObject().put("call", v.name).put("with", p).put("title", if (v.name.endsWith(".toggle")) "Switch ${v.noun.ifEmpty { v.title.lowercase() }} over" else if (v.name == "time.wait") "Wait ${p.optString("for")}" else v.would(p)).apply { if (v.reads) put("as", nameFor(v)) }

    private fun nameFor(v: Verb): String {
        val base = mapOf("media" to "music", "notification" to "notes", "app" to "apps")[v.entity] ?: v.entity
        val used = HashSet<String>().also { u -> walk(steps) { s -> s.optString("as").takeIf { it.isNotEmpty() }?.let(u::add) } }
        var n = base; var k = 2
        while (n in used) n = "$base${k++}"
        return n
    }

    // Puts a step where the next one goes; an if takes the next ones into its Then.
    private fun insert(st: JSONObject, into: Boolean = false, keep: Boolean = false) {
        if (!keep) remember()
        lastAdded = st; follow = true; mode = ""; family = ""; started = true
        val items = this.into.objects().toMutableList()
        items.add(at.coerceIn(0, items.size), st)
        while (this.into.length() > 0) this.into.remove(0)
        items.forEach { this.into.put(it) }
        if (into && st.has("then")) { this.into = st.getJSONArray("then"); at = 0 } else at++
        root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        changed()
    }

    // ---- Live --------------------------------------------------------------

    private fun changed(keepTray: Boolean = false) {
        if (keepTray) { later(); return }
        refresh()
        later()
    }

    private val again = Runnable { runLive() }
    private fun later() { act.main.removeCallbacks(again); act.main.postDelayed(again, 120) }

    // Runs it as Try does: reads for real, acts held. A pretended read is put
    // in as its value, so the rest runs as if the phone had said that.
    private var afterRun: (() -> Unit)? = null
    private fun runLive(asking: Boolean = false) {
        val mine = ++runs
        val back = IdentityHashMap<JSONObject, JSONObject>()
        val faked = IdentityHashMap<JSONObject, String>()
        val copy = copySteps(steps, back, faked)
        val ev = start?.optJSONObject("when")
        val args = if (ev != null) JSONObject().put(ev.optString("as").ifEmpty { "event" }, sample) else JSONObject()
        work.execute {
            val found = IdentityHashMap<JSONObject, Pair<String, Any?>>()
            faked.forEach { (orig, words) -> found[orig] = "pretend" to words }
            val r = engine.trySteps(copy, args, quiet = !asking) { s, kind, v -> back[s]?.let { found[it] = kind to v } }
            act.main.post {
                if (mine != runs) return@post
                live.clear(); live.putAll(found)
                found.forEach { (s, p) -> if (p.first == "did") lastReal[s] = p.second }
                if (!r.ok) lastFailed(r.error)
                if (dragging) paintLive() else refresh(tray = false)
                afterRun?.let { afterRun = null; it() }
            }
        }
    }

    private fun lastFailed(error: String?) { trayLine.text = "Stopped: ${error ?: "that didn't work"}" }

    private fun copySteps(list: JSONArray, back: IdentityHashMap<JSONObject, JSONObject>, faked: IdentityHashMap<JSONObject, String>): JSONArray = JSONArray().also { out ->
        list.objects().forEach { s ->
            val p = pretend[s]
            val real = lastReal[s] as? JSONObject
            if (p != null && real != null && s.optString("as").isNotEmpty()) {
                val value = JSONObject(real.toString()).put(p.first, p.second)
                faked[s] = "pretend ${p.first} ${fmt(p.second)}"
                out.put(JSONObject().put("set", s.optString("as")).put("to", value))
                return@forEach
            }
            val c = JSONObject(s.toString())
            listOf("then", "else", "do", "repeat", "try", "catch").forEach { k -> s.optJSONArray(k)?.let { c.put(k, copySteps(it, back, faked)) } }
            back[c] = s
            out.put(c)
        }
    }

    private fun hideKeys() {
        name.clearFocus()
        act.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(name.windowToken, 0)
    }

    // A name from what it does, when none was given.
    private fun firstWords(): String = (steps.objects().firstOrNull { it.has("if") } ?: steps.objects().firstOrNull())?.optString("title")?.ifEmpty { null } ?: "Mine"

    private fun tryIt() {
        hideKeys()
        if (steps.length() == 0) { act.notice("Add a step first", null); return }
        pretend.clear()
        afterRun = {
        val held = ArrayList<String>()
        walk(steps) { s -> live[s]?.takeIf { it.first == "held" }?.let { held += it.second.toString() } }
        act.notice(if (held.isEmpty()) "Tried it, nothing done: nothing would change" else "Tried it, nothing done: it would ${held.first().replaceFirstChar { it.lowercase() }}" + if (held.size > 1) " and ${held.size - 1} more" else "", null)
        }
        runLive(asking = true)
    }

    private fun keep() {
        hideKeys()
        if (steps.length() == 0) { act.notice("Add a step first", null); return }
        val empty = find(steps) { it.has("if") && (it.optJSONArray("then")?.length() ?: 0) == 0 && (it.optJSONArray("else")?.length() ?: 0) == 0 }
        if (empty != null) { act.notice("“${empty.optString("title")}” has nothing under Then or Otherwise yet", null); return }
        var longWait: String? = null
        walk(steps) { x -> if (x.optString("call") == "time.wait") x.optJSONObject("with")?.optString("for")?.let { f -> val n = f.dropLast(1).toIntOrNull() ?: 0; if ((f.endsWith("h") && n > 0) || (f.endsWith("m") && n > 15)) longWait = f } }
        if (longWait != null && !waitOk) {
            act.ask.confirm("A wait of $longWait may not happen", "If the phone restarts or Android closes Boldly while it waits, the rest never runs. For a time of day, use “When you tap it” at the top and pick At a time.", "Keep it anyway", no = "Change it") { waitOk = true; keep() }
            return
        }
        var silences = false
        walk(steps) { x -> if (x.optString("call") == "sound.mode" && x.optJSONObject("with")?.optString("mode") == "silent") silences = true }
        val nm = act.getSystemService(android.app.NotificationManager::class.java)
        if (silences && nm != null && !nm.isNotificationPolicyAccessGranted) {
            act.ask.confirm("Let Boldly silence the phone?", "Android only lets apps switch to silent with Do Not Disturb access. Turn it on for Boldly, then come back and tap Keep it.", "Open settings") {
                runCatching { act.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
            }
            return
        }
        if (name.text.toString().isBlank()) {
            val f = act.ask.field("Its name", firstWords().removePrefix("If ").replaceFirstChar { it.uppercase() }).apply { setSelectAllOnFocus(true); post { requestFocus(); selectAll() } }
            act.ask.form("Name it", f, "Keep it", "The name it has on home and in What Boldly can do") {
                name.setText(f.text.toString().trim().ifEmpty { "Mine" }); keep()
            }
            return
        }
        val t = name.text.toString().trim()
        val st = start
        val saved = JSONArray(steps.toString())
        val was = editing
        if (st != null) {
            val r = JSONObject().put("title", t).put("start", st).put("steps", saved)
            val acts = engine.needs(r).filter { !it.risky }
            act.ask.confirm("Turn on “$t”?", (if (acts.isNotEmpty()) "Each time, it will do this without asking:\n" + acts.joinToString("\n") { "• ${it.title}" } + "\n\n" else "") + "Turn it off any time, from What Boldly can do.", "Turn it on") {
                work.execute {
                    engine.allowAlways(r)
                    val made = engine.save(t, saved, was, st)
                    Starts.setOn(act, made, true)
                    act.main.post { close(); act.addToMenu(made, t); kept(made, t, "It's on: it starts by itself. ") { backOn(saved, st) } }
                }
            }
            return
        }
        // What it does without asking is settled here, where it's listed, not
        // at its first run from home. Risky ones still ask every time.
        val acts = engine.needs(JSONObject().put("title", t).put("steps", saved)).filter { !it.risky }
        val save = { always: Boolean ->
            work.execute {
                if (always) engine.allowAlways(JSONObject().put("title", t).put("steps", saved))
                val made = engine.save(t, saved, was, null)
                act.main.post {
                    close()
                    if (was != null) { dirty = false; drafts.edit().clear().apply(); act.reload(); act.notice("“$t” saved", null) }
                    else { act.addToMenu(made, t); kept(made, t, "") {} }
                }
            }
        }
        if (acts.isEmpty()) { save(false); return }
        act.ask.confirm("Let “$t” do this without asking?", acts.joinToString("\n") { "• ${it.title}" }, "Yes, always", other = "Ask each time" to { save(false) }, no = "Cancel") { save(true) }
    }

    // Says where a kept one is, with Put on home right there (not a note that fades).
    private fun kept(made: String, t: String, first: String, then: () -> Unit) {
        dirty = false; drafts.edit().clear().apply()
        act.ask.confirm("Kept “$t”", first + "To run or change it later, open the Playground and pick it under “Change one of yours”.", "Put on home", no = "Done") { ui.place(made); act.closeAll() }
        act.main.postDelayed(then, 600)
    }

    // A routine that quiets the phone at a time: offer one that turns the sound back on.
    private fun backOn(saved: JSONArray, st: JSONObject) {
        if (!st.has("at")) return
        var quiets = false
        walk(saved) { s -> if (s.optString("call") == "sound.mode" && s.optJSONObject("with")?.optString("mode") != "normal") quiets = true }
        val normal = engine.verb("sound.mode") ?: return
        if (!quiets) return
        val times = listOf("4:00", "5:00", "6:00", "7:00", "8:00", "9:00")
        act.ask.pick("Sound back on in the morning?", times.map { "At $it, every day" } + "No thanks") { i ->
            if (i >= times.size) return@pick
            work.execute {
                val steps = JSONArray().put(stepOf(normal, JSONObject().put("mode", "normal")))
                val start = JSONObject().put("at", times[i])
                val r = JSONObject().put("title", "Sound back on").put("start", start).put("steps", steps)
                engine.allowAlways(r)
                val n = engine.save("Sound back on", steps, null, start)
                Starts.setOn(act, n, true)
                act.main.post { act.addToMenu(n, "Sound back on"); act.notice("The sound comes back on at ${times[i]} every day", null) }
            }
        }
    }

    // ---- The tray ------------------------------------------------------------

    private class Key(val label: String, val sub: String, val colour: Int, val tier: String, val group: String, val about: String = "", val run: () -> Unit)

    private fun groupShort(g: Engine.Group) = g.title.split(' ', ',').first()

    private val familyNames = mapOf(
        "torch" to "Torch", "screen" to "Screen", "volume" to "Volume", "sound" to "Sound", "speech" to "Speech", "media" to "Media", "video" to "Video",
        "wifi" to "Wi-Fi", "bluetooth" to "Bluetooth", "nfc" to "NFC", "location" to "Location", "net" to "Network", "radio" to "Radios", "maps" to "Maps",
        "sensors" to "Sensors", "battery" to "Battery", "app" to "Apps", "notification" to "Notifications", "phone" to "Phone", "person" to "People",
        "notice" to "Told", "catchup" to "Catch-up", "code" to "Codes", "memory" to "Memory", "timer" to "Timer", "alarm" to "Alarm", "time" to "Time",
        "event" to "Calendar", "calendar" to "Calendar", "list" to "Lists", "num" to "Numbers", "rand" to "Random", "text" to "Words", "map" to "Fields",
    )
    private fun familyName(e: String) = familyNames[e] ?: e.replaceFirstChar { it.uppercase() }

    private fun verbsOf(g: Engine.Group): List<Verb> = engine.verbs.filter { engine.groupOf(it.entity).id == g.id && it.name != "torch.set" }
    private fun keyOf(v: Verb, sub: String = v.name): Key {
        val g = engine.groupOf(v.entity)
        return Key(v.title, sub, Color.parseColor(g.colour), if (v.reads) "read" else "act", g.id, v.summary) { choose(v) }
    }
    private fun routineKeys(): List<Key> = engine.routines().map { (n, r) -> Key(r.optString("title", n), "my.$n", Color.parseColor(engine.groups[0].colour), "act", "yours", "One of yours") { yours(n, r) } }
    private fun yours(n: String, r: JSONObject) = act.ask.pick(r.optString("title", n), listOf("Open it to change", "Use it as a step here")) { k ->
        if (k == 0) ui.playEdit(n) else insert(JSONObject().put("run", n).put("with", JSONObject()).put("title", r.optString("title", n))) }
    private val ifKey get() = Key("If…", "flow.if", flowInk, "flow", "logic", "Check something, then choose") { addIf() }

    private fun fillTray() {
        trayBody.removeAllViews()
        val where = whereWords()
        when (mode) {
            "" -> { trayLine.text = "New steps go ${where}"; trayBody.addView(homeTray()) }
            "az" -> {
                val all = (engine.verbs.filter { it.name != "torch.set" }.map { keyOf(it) } + routineKeys() + ifKey).sortedBy { it.label.lowercase() }
                trayLine.text = "Every capability, A–Z · ${all.size}"
                val letters = all.map { it.label.first().uppercaseChar() }.distinct()
                trayBody.addView(listTray(listOf(chip("‹ All", look.ink, true) { mode = ""; family = ""; fillTray() }) +
                    letters.map { L -> val on = family == L.toString(); chip(L.toString(), look.ink, on) { family = if (on) "" else L.toString(); fillTray() } },
                    all.filter { family.isEmpty() || it.label.first().uppercaseChar().toString() == family }))
            }
            else -> {
                val g = engine.allGroups().firstOrNull { it.id == mode } ?: run { mode = ""; fillTray(); return }
                val colour = Color.parseColor(g.colour)
                val keys = if (g.id == "yours") routineKeys() else (if (g.id == "logic") listOf(ifKey) else emptyList()) + verbsOf(g).map { keyOf(it) }
                val families = keys.map { it.sub.substringBefore('.') }.distinct()
                val shown = keys.filter { family.isEmpty() || it.sub.substringBefore('.') == family }
                trayLine.text = "${g.title} · $where · ${shown.size}"
                trayBody.addView(listTray(listOf(chip("‹ ${groupShort(g)}", colour, true) { mode = ""; family = ""; fillTray() }) +
                    (if (families.size > 1) families.map { f -> val on = family == f; chip("${familyName(f)} ${keys.count { it.sub.substringBefore('.') == f }}", colour, on, quiet = true) { family = if (on) "" else f; fillTray() } } else emptyList()),
                    shown))
            }
        }
    }

    private fun whereWords(): String {
        val owner = find(steps) { s -> s.optJSONArray("then") === into || s.optJSONArray("else") === into }
        return when {
            owner == null -> if (at >= steps.length()) "at the end" else "after step $at"
            owner.optJSONArray("then") === into -> "under Then"
            else -> "under Otherwise"
        }
    }

    // Suggestions (two wide rows) over the group keys (two rows of five).
    private fun homeTray() = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        val sug = suggestions().take(4)
        sug.chunked(2).forEach { pair ->
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                pair.forEachIndexed { k, key -> addView(keyView(key, wide = true), LinearLayout.LayoutParams(0, -1, 1f).apply { if (k == 0) marginEnd = px(8f) }) }
                if (pair.size == 1) addView(View(act), LinearLayout.LayoutParams(0, -1, 1f))
            }, LinearLayout.LayoutParams(-1, px(48f)).apply { bottomMargin = px(8f) })
        }
        val groups = engine.allGroups()
        val keys = groups.map { g -> groupKey(g) } + azKey()
        keys.chunked(5).take(2).forEach { row ->
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                row.forEachIndexed { k, v -> addView(v, LinearLayout.LayoutParams(0, -1, 1f).apply { if (k < 4) marginEnd = px(6f) }) }
                repeat(5 - row.size) { addView(View(act), LinearLayout.LayoutParams(0, -1, 1f)) }
            }, LinearLayout.LayoutParams(-1, px(48f)).apply { bottomMargin = px(8f) })
        }
    }

    private fun groupKey(g: Engine.Group): View {
        val colour = Color.parseColor(g.colour)
        val vs = if (g.id == "yours") emptyList() else verbsOf(g)
        val reads = vs.count { it.reads } + if (g.id == "logic") 1 else 0
        val acts = if (g.id == "yours") engine.routines().size else vs.count { !it.reads }
        return LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(16f); setColor(if (look.dark) Wash.blend(look.card, colour, 0.22f) else Wash.blend(Color.WHITE, colour, 0.14f)) }
            contentDescription = g.title
            addView(text(groupShort(g), 13f, look.ink, bold = true).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER })
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                if (reads > 0) addView(TierMark(act, look.dark, "read", 10f))
                if (reads > 0 && acts > 0) addView(View(act), LinearLayout.LayoutParams(px(4f), 1))
                if (acts > 0) addView(TierMark(act, look.dark, "act", 10f))
            })
            setOnClickListener { mode = g.id; family = ""; fillTray() }
            setOnLongClickListener { if (g.id == "yours") return@setOnLongClickListener false; it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); ring(g); true }
        }
    }

    private fun azKey() = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        background = GradientDrawable().apply { cornerRadius = dp(16f); setColor(card); setStroke(px(1f), Wash.alpha(look.ink, 0.12f)) }
        addView(text("A–Z", 13f, look.ink, bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2))
        addView(text("every one", 10.5f, look.soft, bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2))
        setOnClickListener { mode = "az"; family = ""; fillTray() }
    }

    private fun listTray(chips: List<View>, keys: List<Key>) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        addView(HorizontalScrollView(act).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; chips.forEach { addView(it, LinearLayout.LayoutParams(-2, px(32f)).apply { marginEnd = px(6f) }) } })
        }, LinearLayout.LayoutParams(-1, px(32f)).apply { bottomMargin = px(8f) })
        val grid = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        keys.chunked(3).forEach { row ->
            grid.addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                row.forEachIndexed { k, key -> addView(keyView(key), LinearLayout.LayoutParams(0, -1, 1f).apply { if (k < 2) marginEnd = px(6f) }) }
                repeat(3 - row.size) { addView(View(act), LinearLayout.LayoutParams(0, -1, 1f)) }
            }, LinearLayout.LayoutParams(-1, px(48f)).apply { bottomMargin = px(6f) })
        }
        addView(ScrollView(act).apply { isVerticalScrollBarEnabled = true; addView(grid) }, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun chip(t: String, colour: Int, on: Boolean, quiet: Boolean = false, run: () -> Unit) = text(t, 12f, if (on && !quiet) Color.WHITE else if (on) Wash.blend(colour, look.ink, 0.4f) else look.ink, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(px(12f), 0, px(12f), 0)
        background = GradientDrawable().apply {
            cornerRadius = dp(16f)
            when { on && !quiet -> setColor(colour); on -> { setColor(Wash.blend(card, colour, 0.16f)); setStroke(px(1f), colour) }; else -> { setColor(card); setStroke(px(1f), Wash.alpha(look.ink, 0.14f)) } }
        }
        setOnClickListener { run() }
    }

    // A key: a bar in its group's colour, the name, and under it whether it
    // reads or acts and its verb (or, for a suggestion, why).
    private fun keyView(k: Key, wide: Boolean = false): View = FrameLayout(act).apply {
        background = GradientDrawable().apply { cornerRadius = dp(if (wide) 16f else 14f); setColor(keyBack(k.tier)); setStroke(px(1f), keyLine(k.tier)) }
        addView(View(act).apply { background = GradientDrawable().apply { cornerRadius = dp(2f); setColor(k.colour) } }, FrameLayout.LayoutParams(px(if (wide) 4f else 3f), -1).apply { topMargin = px(10f); bottomMargin = px(10f) })
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(12f), 0, px(6f), 0)
            addView(text(k.label, if (wide) 14f else 13f, look.ink, bold = true).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(TierMark(act, look.dark, k.tier, 10f))
                if (wide) addView(text(" " + when (k.tier) { "read" -> "checks"; "flow" -> "choice"; else -> "does" }, 11f, when (k.tier) { "read" -> readInk; "flow" -> flowInk; else -> actInk }, bold = true))
                addView(text(" " + (if (wide) k.sub else k.about.ifEmpty { k.sub }), if (wide) 11f else 10.5f, look.soft).apply {
                    isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END
                })
            })
        }, FrameLayout.LayoutParams(-1, -1))
        setOnClickListener { k.run() }
        setOnLongClickListener { if (k.group == "yours") return@setOnLongClickListener false; it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); engine.allGroups().firstOrNull { g -> g.id == k.group }?.let(::ring); true }
    }

    // What fits where the next one goes, likeliest first, each with why.
    private fun suggestions(): List<Key> {
        val out = ArrayList<Key>()
        val here = into.objects()
        fun add(k: Key?) { if (k != null && out.none { it.label == k.label }) out += k }
        fun fresh(v: Verb) = here.none { it.optString("call") == v.name } && !v.name.endsWith(".toggle") && v.name != "torch.set"
        val before = readsBefore()
        val prev = here.getOrNull(at - 1)?.takeIf { engine.verb(it.optString("call"))?.reads == true && it.optString("as").isNotEmpty() }
        // Straight after a question nothing checks yet: what to check, ready to fill.
        if (prev != null && !asks(prev, here.getOrNull(at)) && find(steps) { it.optJSONObject("if")?.optString("value")?.startsWith("\$${prev.optString("as")}.") == true } == null)
            checks(prev).take(2).forEach { c -> add(Key(c.label + "…", "then do something", flowInk, "flow", "logic") { remember(); insert(JSONObject().put("if", c.cond).put("title", c.label).put("then", JSONArray()).put("else", JSONArray()), into = true, keep = true) }) }
        // Inside a branch: what goes with what it found (the torch is on: turn it off).
        val owner = find(steps) { s -> s.optJSONArray("then") === into || s.optJSONArray("else") === into }
        if (owner != null) {
            val c = owner.getJSONObject("if")
            val ref = c.optString("value").removePrefix("$").substringBefore('.')
            val read = find(steps) { it.optString("as") == ref }?.let { engine.verb(it.optString("call")) }
            if (read != null) {
                val acts = engine.verbs.filter { !it.reads && it.entity == read.entity && fresh(it) }
                val yes = c.opt("than") == true && c.optString("op") == "=="
                val no = c.opt("than") == false && c.optString("op") == "=="
                // Whether, in this branch, the thing is on (true), off (false) or neither (null).
                val isOn = when { yes -> owner.optJSONArray("then") === into; no -> owner.optJSONArray("else") === into; else -> null }
                val offWords = listOf("off", "stop", "pause", "mute", "close")
                val onWords = listOf("on", "start", "play", "unmute", "open")
                val fit = when (isOn) {
                    true -> acts.filter { a -> offWords.any { a.name.substringAfterLast('.') == it } }
                    false -> acts.filter { a -> onWords.any { a.name.substringAfterLast('.') == it } }
                    null -> acts
                }
                (fit.ifEmpty { acts }).take(2).forEach { add(keyOf(it, "for ${read.noun.ifEmpty { read.title.lowercase() }}")) }
            }
            engine.verb("notice.tell")?.takeIf(::fresh)?.let { add(keyOf(it, "tell you what it found")) }
        }
        // Acts on the same thing as the step before.
        val last = here.getOrNull(at - 1)?.let { engine.verb(it.optString("call")) }
        if (last != null && last.reads) engine.verbs.filter { it.entity == last.entity && !it.reads && fresh(it) }.take(1).forEach { add(keyOf(it, "also for ${last.noun.ifEmpty { last.title.lowercase() }}")) }
        if (before.isEmpty()) add(Key("If…", "check something first", flowInk, "flow", "logic") { addIf() })
        engine.recent().mapNotNull(engine::verb).filter(::fresh).take(3).forEach { add(keyOf(it, "used lately")) }
        listOf("torch.get", "battery.get", "notice.tell", "media.now", "volume.set", "timer.start").mapNotNull(engine::verb).filter(::fresh).forEach { add(keyOf(it, "a good start")) }
        return out
    }

    // ---- The ring ------------------------------------------------------------

    // Hold a group: its families round the centre, the picked family's
    // capabilities round the outside. Tap one to add it.
    private fun ring(g: Engine.Group) {
        val keys = if (g.id == "yours") routineKeys() else (if (g.id == "logic") listOf(ifKey) else emptyList()) + verbsOf(g).map { keyOf(it) }
        if (keys.isEmpty()) return
        val fams = keys.map { it.sub.substringBefore('.') }.distinct()
        val view = RingView(act, look, Color.parseColor(g.colour), g.title, fams.map(::familyName),
            keys.groupBy { familyName(it.sub.substringBefore('.')) }.mapValues { (_, ks) -> ks.map { RingView.Item(it.label, it.tier) } }) { fam, i ->
            closeRing()
            when (i) {
                -2 -> {}
                -1 -> { mode = g.id; family = fams.firstOrNull { familyName(it) == fam }.orEmpty(); fillTray() }
                else -> keys.filter { familyName(it.sub.substringBefore('.')) == fam }.getOrNull(i)?.run?.invoke()
            }
        }
        ringView = view
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        view.alpha = 0f; view.animate().alpha(1f).setDuration(140).start()
    }
    private var ringView: View? = null
    private fun closeRing() { ringView?.let { root.removeView(it) }; ringView = null }

    // ---- Strands -------------------------------------------------------------

    private fun startFlow() {
        if (flow != null || !ValueAnimator.areAnimatorsEnabled()) return
        flow = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1100; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            addUpdateListener { a -> phase = a.animatedValue as Float; strands.forEach { it.invalidate() } }
            start()
        }
    }
    private var phase = 0f

    // A column of blocks: a strand runs down the icons from each to the next.
    private inner class Strands(c: Context) : LinearLayout(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2.5f); strokeCap = Paint.Cap.ROUND; color = Wash.alpha(look.accent, 0.55f) }
        private val path = Path()
        init { setWillNotDraw(false) }
        override fun dispatchDraw(c: Canvas) {
            paint.pathEffect = DashPathEffect(floatArrayOf(dp(3f), dp(7f)), -phase * dp(10f))
            val x = dp(32f)
            for (i in 0 until childCount - 1) {
                val a = getChildAt(i); val b = getChildAt(i + 1)
                val y0 = a.bottom.toFloat(); val y1 = b.top.toFloat()
                if (y1 - y0 < dp(4f)) continue
                path.reset(); path.moveTo(x, y0); path.cubicTo(x + dp(10f), (y0 + y1) / 2, x - dp(10f), (y0 + y1) / 2, x, y1)
                c.drawPath(path, paint)
            }
            super.dispatchDraw(c)
        }
    }

    // An if: strands from the check down to Then and Otherwise; the way it
    // goes now is lit, the other quiet.
    private inner class Branches(c: Context) : LinearLayout(c) {
        var lit = -1
        private val on = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(3f); strokeCap = Paint.Cap.ROUND; color = 0xFFE0A100.toInt() }
        private val off = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2f); strokeCap = Paint.Cap.ROUND; color = Wash.alpha(look.ink, 0.18f) }
        private val path = Path()
        init { setWillNotDraw(false) }
        override fun dispatchDraw(c: Canvas) {
            if (childCount >= 2) {
                val head = getChildAt(0); val row = getChildAt(1) as? ViewGroup
                if (row != null && row.childCount == 2) {
                    on.pathEffect = DashPathEffect(floatArrayOf(dp(3f), dp(7f)), -phase * dp(10f))
                    for (k in 0..1) {
                        val col = row.getChildAt(k)
                        val x0 = head.left + head.width * (if (k == 0) 0.3f else 0.7f)
                        val y0 = head.bottom.toFloat()
                        val x1 = row.left + col.left + dp(32f)
                        val y1 = row.top + col.top + dp(22f)
                        path.reset(); path.moveTo(x0, y0); path.cubicTo(x0, (y0 + y1) / 2, x1, (y0 + y1) / 2, x1, y1)
                        c.drawPath(path, if (lit == k) on else off)
                    }
                }
            }
            super.dispatchDraw(c)
        }
    }

    // ---- Helpers -------------------------------------------------------------

    private fun text(t: String, size: Float, colour: Int, bold: Boolean = false) = TextView(act).apply {
        text = t; textSize = size; setTextColor(colour)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun button(t: String, strong: Boolean, run: () -> Unit) = text(t, 16f, if (strong) Color.WHITE else look.ink, bold = true).apply {
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { cornerRadius = dp(26f); setColor(if (strong) look.accent else card) }
        elevation = dp(2f)
        setOnClickListener { run() }
    }

    private fun fmt(d: Double) = if (d == Math.floor(d)) d.toLong().toString() else "%.1f".format(d)

    private fun walk(list: JSONArray, f: (JSONObject) -> Unit) {
        list.objects().forEach { s -> f(s); listOf("then", "else", "do", "repeat", "try", "catch").forEach { k -> s.optJSONArray(k)?.let { walk(it, f) } } }
    }
    private fun find(list: JSONArray, test: (JSONObject) -> Boolean): JSONObject? { var hit: JSONObject? = null; walk(list) { if (hit == null && test(it)) hit = it }; return hit }
    private fun contains(s: JSONObject, list: JSONArray): Boolean { var yes = false; listOf("then", "else").forEach { k -> s.optJSONArray(k)?.let { b -> if (b === list) yes = true; b.objects().forEach { c -> if (contains(c, list)) yes = true } } }; return yes }

    // Every "$x.y" an if looks at.
    private fun refs(list: JSONArray): List<String> = ArrayList<String>().also { out -> walk(list) { s -> s.optJSONObject("if")?.optString("value")?.takeIf { it.startsWith("$") }?.let { out += it.drop(1) } } }

    // The reads that come before where the next step goes, nearest last.
    private fun readsBefore(): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        fun go(list: JSONArray): Boolean {
            list.objects().forEachIndexed { i, s ->
                if (list === into && i >= at) return true
                if (engine.verb(s.optString("call"))?.reads == true && s.optString("as").isNotEmpty()) out += s
                for (k in listOf("then", "else")) { val b = s.optJSONArray(k) ?: continue; val mark = out.size; if (go(b)) return true; while (out.size > mark) out.removeAt(out.size - 1) }
            }
            return list === into
        }
        go(steps)
        return out
    }
}

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

// Reads, acts, flow: an eye, a bolt, a diamond. Shape and colour both, so
// they read apart without colour.
@SuppressLint("ViewConstructor")
class TierMark(c: Context, dark: Boolean, private val tier: String, size: Float = 12f) : View(c) {
    private val s = c.dp(size)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = when (tier) { "read" -> if (dark) 0xFF8FB0FF.toInt() else 0xFF2F5FD0.toInt(); "act" -> if (dark) 0xFFFF8F5E.toInt() else 0xFFD2511F.toInt(); else -> if (dark) 0xFFA5B0C8.toInt() else 0xFF6A7590.toInt() }
        style = if (tier == "act") Paint.Style.FILL else Paint.Style.STROKE
        strokeWidth = s * 0.11f; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(s.toInt(), s.toInt())
    override fun onDraw(c: Canvas) {
        val u = s / 24f
        path.reset()
        when (tier) {
            "read" -> {
                path.moveTo(2 * u, 12 * u); path.quadTo(12 * u, 1 * u, 22 * u, 12 * u); path.quadTo(12 * u, 23 * u, 2 * u, 12 * u); path.close()
                c.drawPath(path, paint); c.drawCircle(12 * u, 12 * u, 3 * u, paint)
            }
            "act" -> { path.moveTo(13 * u, 2 * u); path.lineTo(4 * u, 14 * u); path.lineTo(11 * u, 14 * u); path.lineTo(10 * u, 22 * u); path.lineTo(19 * u, 10 * u); path.lineTo(12 * u, 10 * u); path.close(); c.drawPath(path, paint) }
            else -> { path.moveTo(12 * u, 3 * u); path.lineTo(21 * u, 12 * u); path.lineTo(12 * u, 21 * u); path.lineTo(3 * u, 12 * u); path.close(); c.drawPath(path, paint) }
        }
    }
}

// A group as a ring, over everything: its families as slices round the
// centre, the picked family's capabilities as keys round the outside, reads
// and acts marked as on the keys. Slide from a slice out to a key, or tap.
// More than twelve in a family: the last key opens the family in the tray.
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class RingView(
    c: Context, private val look: Look, private val colour: Int, private val title: String,
    private val families: List<String>, private val items: Map<String, List<Item>>,
    private val pick: (String, Int) -> Unit,
) : View(c) {
    class Item(val label: String, val tier: String)

    private var picked = 0
    private val d = c.resources.displayMetrics.density
    private val r0 = 50 * d
    private val r1 = 124 * d
    private val rOut = 156 * d
    private val pw = 74 * d
    private val ph = 38 * d
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d }
    private val label = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11.5f * d; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); textAlign = Paint.Align.CENTER }
    private val big = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f * d; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); color = look.ink }
    private val small = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f * d; color = look.soft }
    private val path = Path()
    private val read = TierMark(c, look.dark, "read", 11f)
    private val act = TierMark(c, look.dark, "act", 11f)
    private val flow = TierMark(c, look.dark, "flow", 11f)
    private val card = if (look.dark) look.card else Color.WHITE
    private val ink get() = Wash.blend(colour, look.ink, 0.45f)

    init {
        isClickable = true
        contentDescription = "$title, ${families.size} families"
        listOf(read, act, flow).forEach { it.measure(0, 0); it.layout(0, 0, it.measuredWidth, it.measuredHeight) }
    }

    private val cx get() = width / 2f
    private val cy get() = height * 0.6f
    private fun shown(): List<Item> = items[families[picked]].orEmpty().let { if (it.size > 12) it.take(11) + Item("More…", "flow") else it }
    private fun angle(i: Int, n: Int) = -Math.PI / 2 + i * 2 * Math.PI / n
    private fun slot(i: Int, n: Int) = (cx + rOut * Math.cos(angle(i, maxOf(n, 6))).toFloat()) to (cy + rOut * Math.sin(angle(i, maxOf(n, 6))).toFloat())

    override fun onDraw(c: Canvas) {
        c.drawColor(Wash.alpha(look.paper, 0.95f))
        val n = families.size
        val all = items.values.sumOf { it.size }
        small.color = ink; small.letterSpacing = 0.12f
        c.drawText("$all CAPABILITIES", 24 * d, cy - rOut - 92 * d, small)
        c.drawText(title, 24 * d, cy - rOut - 66 * d, big)
        small.color = look.soft; small.letterSpacing = 0f
        c.drawText("Slide to a family, then out to one. ${families[picked]}: ${items[families[picked]].orEmpty().size}.", 24 * d, cy - rOut - 44 * d, small)
        // The outer track, then the slices.
        fill.style = Paint.Style.STROKE; fill.strokeWidth = 44 * d; fill.color = Wash.alpha(colour, 0.16f)
        c.drawCircle(cx, cy, rOut, fill)
        fill.style = Paint.Style.FILL
        val oval = android.graphics.RectF(cx - r1, cy - r1, cx + r1, cy + r1)
        val inner = android.graphics.RectF(cx - r0, cy - r0, cx + r0, cy + r0)
        for (i in 0 until n) {
            val a0 = Math.toDegrees(angle(i, n)).toFloat(); val sweep = 360f / n
            path.reset(); path.arcTo(oval, a0, sweep); path.arcTo(inner, a0 + sweep, -sweep); path.close()
            fill.color = if (i == picked) ink else if (look.dark) Wash.blend(look.card, colour, 0.25f) else Wash.blend(Color.WHITE, colour, 0.16f)
            c.drawPath(path, fill)
            line.color = look.paper; line.strokeWidth = 3 * d; c.drawPath(path, line)
            val am = Math.toRadians((a0 + sweep / 2).toDouble())
            val rm = if (n == 1) 0f else (r0 + r1) / 2
            val x = cx + rm * Math.cos(am).toFloat(); val y = cy + (if (n == 1) -88 * d else rm * Math.sin(am).toFloat())
            label.color = if (i == picked) Color.WHITE else ink
            c.drawText(families[i].let { if (it.length > 11) it.take(10) + "…" else it }, x, y, label)
            c.drawText(items[families[i]].orEmpty().size.toString(), x, y + 14 * d, label)
        }
        fill.color = card; c.drawCircle(cx, cy, r0 - 6 * d, fill)
        label.color = look.ink; c.drawText(title.split(' ', ',').first(), cx, cy, label)
        label.color = look.soft; c.drawText("close", cx, cy + 15 * d, label)
        // The picked family's capabilities.
        val list = shown()
        list.forEachIndexed { i, it ->
            val (x, y) = slot(i, list.size)
            val r = android.graphics.RectF(x - pw / 2, y - ph / 2, x + pw / 2, y + ph / 2)
            fill.color = when (it.tier) { "act" -> if (look.dark) Wash.blend(look.card, 0xFFE0603A.toInt(), 0.2f) else 0xFFFFF4EE.toInt(); else -> card }
            fill.setShadowLayer(4 * d, 0f, 2 * d, 0x22101626)
            c.drawRoundRect(r, ph / 2, ph / 2, fill)
            fill.clearShadowLayer()
            line.strokeWidth = 1.5f * d; line.color = if (it.tier == "act") Wash.alpha(0xFFE0603A.toInt(), 0.5f) else Wash.alpha(colour, 0.6f)
            c.drawRoundRect(r, ph / 2, ph / 2, line)
            // The mark sits on the key's corner, as a badge.
            fill.color = card; c.drawCircle(r.left + 6 * d, r.top + 3 * d, 9 * d, fill)
            c.save(); c.translate(r.left + 6 * d - 5.5f * d, r.top + 3 * d - 5.5f * d)
            (when (it.tier) { "act" -> act; "read" -> read; else -> flow }).draw(c); c.restore()
            label.color = look.ink
            val layout = android.text.StaticLayout.Builder.obtain(it.label, 0, it.label.length, label, (pw - 10 * d).toInt()).setAlignment(android.text.Layout.Alignment.ALIGN_NORMAL).setMaxLines(2).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
            c.save(); c.translate(x, y - layout.height / 2f); layout.draw(c); c.restore()
        }
    }

    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        val dx = e.x - cx; val dy = e.y - cy
        val r = Math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE -> if (r in r0..r1 + 8 * d) {
                val a = (Math.atan2(dy.toDouble(), dx.toDouble()) + Math.PI / 2 + 2 * Math.PI) % (2 * Math.PI)
                val i = (a / (2 * Math.PI / families.size)).toInt().coerceIn(0, families.size - 1)
                if (i != picked) { picked = i; performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); invalidate() }
            }
            android.view.MotionEvent.ACTION_UP -> {
                val list = shown()
                val hit = list.indices.firstOrNull { i -> val (x, y) = slot(i, list.size); Math.abs(e.x - x) < pw / 2 + 4 * d && Math.abs(e.y - y) < ph / 2 + 4 * d }
                when {
                    hit != null -> pick(families[picked], if (list[hit].label == "More…" && hit == 11) -1 else hit)
                    r < r0 || r > rOut + 40 * d -> pick("", -2)
                }
            }
        }
        return true
    }
}
