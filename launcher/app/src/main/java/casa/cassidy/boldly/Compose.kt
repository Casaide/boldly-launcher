package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.IdentityHashMap
import java.util.concurrent.Executors

// Put together: a few of the phone's abilities as one of yours. Steps are
// cards joined by a line, in the engine's own routine format (call, if with
// then/else), so the Go engine runs the same file. A read offers what to do
// with its answer ("If the torch is on"); Try runs the reads for real and
// shows each answer on its card; acts are only described until it's kept.
class Composer(private val act: HomeActivity, private val ui: AbilityUi) {
    private val engine get() = act.engine
    private val look get() = act.setup.look
    private val work = Executors.newSingleThreadExecutor()

    private var steps = JSONArray()
    private var title = ""
    private var editing: String? = null
    private var place = 0 // 0 hold menu, 1 home
    // What Try found, by step: the words shown on its card.
    private val answers = IdentityHashMap<JSONObject, Pair<String, String>>()
    private var tried: List<Tried> = emptyList()
    private var trying = false
    // How it starts by itself ({at}, {every}, {when}), or null when you start
    // it; for a "when", only: the "Only if" on the event's reading, and
    // sample: a reading to pretend with.
    private var start: JSONObject? = null
    private var only: JSONObject? = null
    private var sample = JSONObject()
    private var pretended = ""
    private val picker by lazy { StartPicker(act, ui) }
    private lateinit var keepButton: TextView

    // One line of what Try found: "Found" with the answer drawn as it is.
    private class Tried(val head: String, val text: String, val call: String = "", val value: Any? = null)

    private lateinit var root: FrameLayout
    private lateinit var flow: FlowList
    private lateinit var below: LinearLayout
    private lateinit var triedCard: LinearLayout
    private lateinit var name: EditText

    private val card get() = if (look.dark) look.card else Color.WHITE
    private val chipBack get() = if (look.dark) Wash.blend(look.card, look.accent, 0.22f) else Wash.blend(Color.WHITE, look.accent, 0.12f)
    private fun dp(v: Float) = act.dp(v)
    private fun px(v: Float) = act.dp(v).toInt()

    fun open(from: JSONArray = JSONArray(), named: String = "", file: String? = null, starts: JSONObject? = null) {
        act.abilities.card.close(now = true)
        steps = JSONArray(from.toString())
        title = named
        editing = file
        start = starts?.takeIf { it.length() > 0 }?.let { JSONObject(it.toString()) }
        only = null; sample = JSONObject(); pretended = ""
        // A "when" whose steps are one if on the event's reading: that if is its "Only if".
        val as_ = start?.optJSONObject("when")?.optString("as")?.ifEmpty { "event" }
        val one = steps.optJSONObject(0)
        if (as_ != null && steps.length() == 1 && one != null && !one.has("else") && one.optJSONObject("if")?.optString("value")?.startsWith("\$$as_.") == true) {
            only = one.getJSONObject("if"); steps = one.optJSONArray("then") ?: JSONArray()
        }
        answers.clear(); tried = emptyList()
        build()
        act.arrange.openSheet(root)
    }

    // ---- The screen ------------------------------------------------------

    private fun build() {
        root = SwipeScrim(act) { act.arrange.closeFolder() }
        val page = FrameLayout(act).apply { isClickable = true; setBackgroundColor(look.paper) }
        act.wall?.let { w -> page.addView(ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(w) }, FrameLayout.LayoutParams(-1, -1)) }
        page.addView(View(act).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Wash.alpha(look.paper, 0.94f), Wash.alpha(look.paper, 0.88f), Wash.alpha(look.paper, 0.6f)))
        }, FrameLayout.LayoutParams(-1, -1))

        val column = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12f), px(36f), px(12f), px(300f)) }
        column.addView(header())
        flow = FlowList(act, look.accent) { from, to -> move(from, to) }.apply { orientation = LinearLayout.VERTICAL }
        column.addView(flow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14f) })
        below = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        column.addView(below, LinearLayout.LayoutParams(-1, -2))
        page.addView(Glide(act).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; addView(column) }, FrameLayout.LayoutParams(-1, -1))
        page.addView(bottom(), FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        refresh()
    }

    private fun header() = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(act).apply {
                setImageDrawable(act.getDrawable(R.drawable.g_left)?.mutate()?.apply { setTint(look.ink) })
                contentDescription = "Back"
                setPadding(px(8f), px(10f), px(8f), px(10f))
                setOnClickListener { act.arrange.closeFolder() }
            }, LinearLayout.LayoutParams(px(40f), px(44f)))
            addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))
            // Code: the same routine as text, while building it.
            addView(text("Code", 14f, look.accent, bold = true).apply { setPadding(px(10f), px(10f), px(10f), px(10f)); setOnClickListener { codeOn = !codeOn; setTextColor(if (codeOn) look.ink else look.accent); refresh() } })
            addView(text("Make with ${act.agentName()}", 14f, look.accent, bold = true).apply { setPadding(px(10f), px(10f), px(6f), px(10f)); setOnClickListener { describe() } })
        })
        addView(text("PUT TOGETHER", 13f, look.accent, bold = true).apply { letterSpacing = 0.2f; setPadding(px(4f), px(4f), 0, 0) })
        name = EditText(act).apply {
            hint = "Name it"; setText(title); textSize = 34f; setTextColor(look.ink); setHintTextColor(Wash.alpha(look.ink, 0.35f))
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); letterSpacing = -0.02f
            background = null; setPadding(px(4f), px(2f), px(4f), 0); isSingleLine = true
        }
        addView(name)
    }

    private fun bottom() = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(12f), px(10f), px(12f), px(20f))
        triedCard = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16f), px(12f), px(16f), px(12f))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Wash.blend(card, look.accent, 0.12f), card, Wash.blend(card, Wash.colours(act.setup).last(), 0.1f))).apply {
                cornerRadius = dp(22f); setStroke(px(1f), Wash.alpha(look.ink, 0.1f))
            }
            elevation = dp(6f)
            visibility = View.GONE
        }
        addView(triedCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(10f) })
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(4f), 0, px(4f), px(10f))
            addView(text("Show in", 13f, look.soft).apply { setPadding(0, 0, px(10f), 0) })
            addView(segments(listOf("Hold menu", "Home"), place) { place = it }, LinearLayout.LayoutParams(0, -2, 1f))
        })
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(button("Try it", false) { tryIt() }, LinearLayout.LayoutParams(0, px(48f), 1f).apply { marginEnd = px(10f) })
            addView(button("Keep it", true) { keep() }.also { b -> keepButton = (0 until b.childCount).map(b::getChildAt).filterIsInstance<TextView>().last() }, LinearLayout.LayoutParams(0, px(48f), 1.4f))
        })
    }

    // Everything under the header, drawn again after any change.
    private var codeOn = false

    private fun refresh() {
        flow.removeAllViews()
        if (codeOn) flow.addView(act.code.view(Syntax.lines(RoutineText.line(act.engine.syntax, JSONObject().put("title", name.text.toString().ifEmpty { "Mine" }).apply { start?.let { put("start", it) } }.put("steps", routineSteps()))), routine = true), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(14f) })
        flow.addView(startCard(), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(14f) })
        if (start != null) only?.let { flow.addView(onlyCard(it), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(14f) }) }
        keepButton.text = if (start != null && editing == null) "Turn it on" else "Keep it"
        steps.objects().forEachIndexed { i, s -> flow.addView(stepCard(s, i), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(14f) }) }
        below.removeAllViews()
        below.addView(button(if (steps.length() == 0) "Add the first step" else "Add a step", false, plus = true) { pick(top = true) { add(it) } },
            LinearLayout.LayoutParams(-2, px(46f)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(2f) })
        val next = suggestions()
        if (next.isNotEmpty()) {
            below.addView(heading(if (steps.length() == 0) "START WITH" else "NEXT"))
            below.addView(chips(next))
        }
        val ready = engine.examples()
        if (ready.isNotEmpty() && steps.length() <= 1) {
            below.addView(heading("READY-MADE"))
            ready.forEach { below.addView(example(it)) }
        }
        showTried()
    }

    // ---- How it starts ------------------------------------------------------

    // The steps as saved: inside the "Only if" when there is one.
    private fun routineSteps(): JSONArray = only?.let { JSONArray().put(JSONObject().put("if", it).put("then", steps)) } ?: steps

    private fun startWords(): String = When.of(JSONObject().put("start", start))?.let { s ->
        if (s.kind == "when") Events.of(s.event)?.title ?: s.event else When.words(s, Starts::eventTitle).replaceFirstChar { it.uppercase() }
    } ?: ""

    // "STARTS BY ITSELF WHEN" with what starts it and Change; or, for one you
    // start yourself, a quiet line offering to make it start by itself.
    private fun startCard(): View = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(14f), px(12f), px(10f), px(12f))
        val s = When.of(JSONObject().put("start", start))
        if (s == null) {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(6f), px(2f), px(6f), px(2f))
            addView(text("Starts when you tap it", 14f, look.soft), LinearLayout.LayoutParams(0, -2, 1f))
            addView(text("Make it start by itself", 14f, look.accent, bold = true).apply { setPadding(px(10f), px(10f), px(4f), px(10f)) })
            setOnClickListener { chooseStart() }
            return@apply
        }
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Wash.blend(card, look.accent, 0.12f), card, Wash.blend(card, Wash.colours(act.setup).last(), 0.1f))).apply {
            cornerRadius = dp(22f); setStroke(px(1f), Wash.alpha(look.ink, 0.08f))
        }
        elevation = dp(5f)
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(text(if (s.kind == "when") "STARTS BY ITSELF WHEN" else "STARTS BY ITSELF", 11f, look.accent, bold = true).apply { letterSpacing = 0.14f }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(text("Change", 13f, look.accent, bold = true).apply { setPadding(px(10f), px(6f), px(4f), px(6f)); setOnClickListener { chooseStart() } })
        })
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, px(8f), 0, 0)
            val glyph = if (s.kind == "when") Events.of(s.event)?.glyph ?: "routine" else "clock"
            addView(ui.icon(glyph, false, 44f, look.accent))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(12f), 0, 0, 0)
                addView(text(startWords(), 16f, look.ink, bold = true))
                if (s.kind == "when") addView(LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, px(4f), 0, 0)
                    addView(text("gives", 12f, look.soft)); addView(chip(s.as_))
                })
            })
        })
        setOnClickListener { chooseStart() }
    }

    // The event's "Only if", as a condition card: "If device.name is Car".
    private fun onlyCard(c: JSONObject): View = shell(true).apply {
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(act).apply {
                setImageDrawable(act.getDrawable(R.drawable.g_if)?.mutate()?.apply { setTint(look.accent) })
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(chipBack) }
                val p = px(11f); setPadding(p, p, p, p)
            }, LinearLayout.LayoutParams(px(44f), px(44f)))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(12f), 0, px(6f), 0)
                addView(text("Only if", 16f, look.ink, bold = true))
                addView(LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(chip(c.optString("value").removePrefix("$")).apply { (layoutParams as LinearLayout.LayoutParams).marginStart = 0 })
                    addView(text("  ${opWords(c.optString("op"))} ${c.opt("than")}", 14f, look.soft))
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(act).apply {
                setImageDrawable(act.getDrawable(R.drawable.g_remove)?.mutate()?.apply { setTint(look.soft) })
                contentDescription = "Remove"
                setPadding(px(10f), px(10f), px(4f), px(10f))
                setOnClickListener { only = null; changed() }
            }, LinearLayout.LayoutParams(px(36f), px(40f)))
        })
    }

    private fun chooseStart() = picker.open { p ->
        start = p.start; only = p.only; sample = p.sample
        answers.clear(); tried = emptyList()
        changed()
    }

    // ---- Step cards --------------------------------------------------------

    private fun stepCard(s: JSONObject, i: Int): View = when {
        s.has("if") -> condCard(s, i)
        else -> callCard(s, i, top = true)
    }

    private fun shell(top: Boolean) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(14f), px(12f), px(10f), px(12f))
        background = GradientDrawable().apply { cornerRadius = dp(if (top) 20f else 16f); setColor(if (top) card else Wash.blend(card, look.ink, 0.04f)) }
        if (top) elevation = dp(5f)
    }

    private fun callCard(s: JSONObject, i: Int, top: Boolean, list: JSONArray = steps): View {
        val v = engine.verb(s.optString("call"))
        val routine = v == null
        return shell(top).apply {
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ui.icon(v?.glyph ?: engine.routine(s.optString("run"))?.let(engine::glyphOf) ?: "routine", routine, if (top) 44f else 36f,
                    v?.let { android.graphics.Color.parseColor(engine.groupOf(it.entity).colour) } ?: look.accent))
                addView(LinearLayout(act).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(px(12f), 0, px(6f), 0)
                    addView(text(s.optString("title").ifEmpty { v?.title ?: engine.title(s.optString("run")) }, 16f, look.ink, bold = true))
                    addView(text(settings(s, v), 12f, look.soft).apply { maxLines = 2 })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                if (v != null) addView(tier(v.reads))
                addView(ImageView(act).apply {
                    setImageDrawable(act.getDrawable(R.drawable.g_remove)?.mutate()?.apply { setTint(look.soft) })
                    contentDescription = "Remove"
                    setPadding(px(10f), px(10f), px(4f), px(10f))
                    setOnClickListener { remove(list, s) }
                }, LinearLayout.LayoutParams(px(36f), px(40f)))
            })
            // What it gives the next step, and after Try what it really was.
            val ans = answers[s]
            val gives = s.optString("as")
            if (ans != null || gives.isNotEmpty()) addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(8f), 0, 0)
                when {
                    ans != null -> { addView(text(if (ans.first == "held") "would" else "found", 13f, look.soft)); addView(chip(ans.second)) }
                    else -> { addView(text("gives", 13f, look.soft)); addView(chip(gives)) }
                }
            })
            // Torch: On, Off or Switch, one tap.
            if (v != null && v.entity == "torch" && !v.reads) {
                val modes = listOf("torch.on", "torch.off", "torch.toggle")
                addView(segments(listOf("On", "Off", "Switch"), modes.indexOf(v.name).let { if (it < 0) 2 else it }) { k ->
                    val nv = engine.verb(modes[k]) ?: return@segments
                    s.put("call", nv.name).put("with", JSONObject()).put("title", nv.would(JSONObject())); changed()
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10f) })
            }
            if (v != null && v.params.isNotEmpty() && v.entity != "torch") setOnClickListener {
                ui.ask(v.title, v.params, s.optJSONObject("with") ?: JSONObject()) { p -> s.put("with", p).put("title", v.would(p)); changed() }
            }
            if (top) setOnLongClickListener { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); flow.lift(this); true }
        }
    }

    private fun condCard(s: JSONObject, i: Int): View = shell(true).apply {
        val ans = answers[s]
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(act).apply {
                setImageDrawable(act.getDrawable(R.drawable.g_if)?.mutate()?.apply { setTint(Color.WHITE) })
                background = GradientDrawable(GradientDrawable.Orientation.BL_TR, Wash.colours(act.setup)).apply { cornerRadius = dp(13f) }
                val p = px(10f); setPadding(p, p, p, p)
            }, LinearLayout.LayoutParams(px(44f), px(44f)))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(12f), 0, px(6f), 0)
                addView(text(s.optString("title").ifEmpty { condWords(s.getJSONObject("if")) }, 16f, look.ink, bold = true))
                addView(text(if (ans != null) (if (ans.first == "yes") "It was, just now" else "It wasn't, just now") else "Tap to change", 12f, look.soft))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(ImageView(act).apply {
                setImageDrawable(act.getDrawable(R.drawable.g_remove)?.mutate()?.apply { setTint(look.soft) })
                contentDescription = "Remove"
                setPadding(px(10f), px(10f), px(4f), px(10f))
                setOnClickListener { remove(steps, s) }
            }, LinearLayout.LayoutParams(px(36f), px(40f)))
        })
        branch(this, s, "then", "Then", if (ans?.first == "no") 0.55f else 1f)
        if (s.has("else")) branch(this, s, "else", "Otherwise", if (ans?.first == "yes") 0.55f else 1f)
        else addView(text("+ Otherwise…", 14f, look.accent, bold = true).apply {
            setPadding(px(4f), px(10f), px(4f), px(2f))
            setOnClickListener { pick(prefer = related(s, false)) { st -> s.put("else", JSONArray().put(st)); changed() } }
        })
        setOnClickListener { editCond(s) }
        setOnLongClickListener { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); flow.lift(this); true }
    }

    private fun branch(into: LinearLayout, s: JSONObject, key: String, label: String, alpha: Float) {
        val list = s.optJSONArray(key) ?: JSONArray().also { s.put(key, it) }
        into.addView(text(label.uppercase(), 11f, look.accent, bold = true).apply { letterSpacing = 0.14f; setPadding(px(4f), px(12f), 0, px(6f)); this.alpha = alpha })
        list.objects().forEachIndexed { j, st -> into.addView(callCard(st, j, top = false, list = list).apply { this.alpha = alpha }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(8f) }) }
        into.addView(text(if (list.length() == 0) "+ Do something" else "+ And…", 14f, look.accent, bold = true).apply {
            setPadding(px(4f), px(4f), px(4f), px(2f))
            setOnClickListener { pick(prefer = related(s, key == "then")) { st -> list.put(st); changed() } }
        })
    }

    private fun tier(reads: Boolean) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(View(act).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (reads) 0xFF83B4F8.toInt() else 0xFFEE8162.toInt()) } }, LinearLayout.LayoutParams(px(7f), px(7f)))
        addView(text(if (reads) "reads" else "acts", 12f, look.soft).apply { setPadding(px(6f), 0, 0, 0) })
    }

    // "on: off", "45 minutes", or the verb's summary when it takes nothing.
    private fun settings(s: JSONObject, v: Verb?): String {
        val w = s.optJSONObject("with") ?: JSONObject()
        if (v == null) return "One of yours"
        if (w.length() == 0) return if (v.params.isEmpty()) v.summary else "Tap to choose"
        return w.keys().asSequence().joinToString(" · ") { k ->
            val x = w.opt(k)
            when { x is Boolean -> "$k ${if (x) "on" else "off"}"; k == "app" -> engine.store.resolve(x.toString())?.label ?: x.toString(); else -> "$k $x" }
        }
    }

    // ---- Conditions ----------------------------------------------------

    // The fields of earlier reads, as things to check: "If the torch is on".
    private class Check(val label: String, val cond: JSONObject, val verb: Verb, val field: String, val yes: Boolean)

    private fun checks(s: JSONObject): List<Check> {
        val v = engine.verb(s.optString("call"))?.takeIf { it.reads } ?: return emptyList()
        val as_ = s.optString("as").ifEmpty { return emptyList() }
        return v.fields.flatMap { (k, f) ->
            val ref = "\$$as_.$k"
            when (f.optString("kind")) {
                "bool" -> listOf(
                    Check("If ${v.noun} ${f.optString("yes")}", JSONObject().put("value", ref).put("op", "==").put("than", true), v, k, true),
                    Check("If ${v.noun} ${f.optString("no")}", JSONObject().put("value", ref).put("op", "==").put("than", false), v, k, false),
                )
                "percent" -> listOf(
                    Check("If ${f.optString("name", v.noun)} is below 20%", JSONObject().put("value", ref).put("op", "<").put("than", 20), v, k, false),
                    Check("If ${f.optString("name", v.noun)} is above 80%", JSONObject().put("value", ref).put("op", ">").put("than", 80), v, k, true),
                )
                else -> emptyList()
            }
        }
    }

    // A condition in words, from the read it looks at.
    private fun condWords(c: JSONObject): String {
        val ref = c.optString("value").removePrefix("$")
        val (as_, k) = ref.substringBefore('.') to ref.substringAfter('.', "")
        val step = steps.objects().firstOrNull { it.optString("as") == as_ }
        val v = step?.let { engine.verb(it.optString("call")) }
        val f = v?.fields?.get(k)
        val than = c.opt("than")
        return when {
            f?.optString("kind") == "bool" && c.optString("op") == "==" -> "If ${v.noun} ${if (than == true) f.optString("yes") else f.optString("no")}"
            f?.optString("kind") == "percent" -> "If ${f.optString("name", v.noun)} is ${opWords(c.optString("op"))} $than%"
            else -> "If $ref ${opWords(c.optString("op"))} ${than ?: ""}".trim()
        }
    }

    private fun opWords(op: String) = mapOf("<" to "below", "<=" to "at most", ">" to "above", ">=" to "at least", "==" to "is", "!=" to "isn't", "empty" to "is empty", "notEmpty" to "has something")[op] ?: op

    // What to offer first after a check: for "the torch is on", Turn it off.
    private fun related(s: JSONObject, then: Boolean): List<JSONObject> {
        val c = s.optJSONObject("if") ?: return emptyList()
        val ref = c.optString("value").removePrefix("$")
        val read = steps.objects().firstOrNull { it.optString("as") == ref.substringBefore('.') }?.let { engine.verb(it.optString("call")) } ?: return emptyList()
        val holds = (c.opt("than") == true) == then
        val out = ArrayList<JSONObject>()
        fun offer(n: String, with: JSONObject = JSONObject(), title: String? = null) { engine.verb(n)?.let { out += JSONObject().put("call", n).put("with", with).put("title", title ?: it.would(with)) } }
        when (read.entity) {
            "torch" -> if (holds) offer("torch.off") else offer("torch.on")
            "media" -> offer("media.toggle", title = if (holds) "Pause it" else "Play it")
            "battery" -> { offer("volume.set", JSONObject().put("level", 30)); offer("torch.off") }
            "volume" -> offer("volume.set", JSONObject().put("level", if (c.optString("op").startsWith(">")) 40 else 70))
        }
        engine.verbs.filter { !it.reads && it.entity == read.entity && out.none { o -> o.optString("call") == it.name } && it.params.isEmpty() }.forEach { offer(it.name) }
        return out
    }

    private fun addCheck(after: JSONObject, ch: Check, otherwise: Boolean = false) {
        val i = steps.objects().indexOf(after)
        val st = JSONObject().put("if", ch.cond).put("title", ch.label).put("then", JSONArray())
        val list = steps.objects().toMutableList().apply { add(i + 1, st) }
        steps = JSONArray(list)
        related(st, true).firstOrNull()?.let { st.getJSONArray("then").put(it) }
        if (otherwise) related(st, false).firstOrNull()?.let { st.put("else", JSONArray().put(it)) }
        changed()
    }

    private fun editCond(s: JSONObject) {
        val c = s.getJSONObject("if")
        val ref = c.optString("value").removePrefix("$")
        val read = steps.objects().firstOrNull { it.optString("as") == ref.substringBefore('.') } ?: return
        val options = checks(read)
        act.ask.pick("Check", options.map { it.label } + "Choose a number…") { k ->
            if (k < options.size) { s.put("if", options[k].cond).put("title", options[k].label); changed() }
            else ui.ask("Below what?", mapOf("level" to "int & >=0 & <=100"), JSONObject().put("level", c.optInt("than", 20))) { p ->
                c.put("op", "<").put("than", p.optInt("level")); s.put("title", condWords(c)); changed()
            }
        }
    }

    // ---- Suggestions and examples ------------------------------------------

    private class Offer(val label: String, val glyph: String, val run: () -> Unit)

    private fun suggestions(): List<Offer> {
        val all = steps.objects()
        val out = ArrayList<Offer>()
        out += Offer("If…", "if") { addIf() }
        // After a read: what to do with its answer.
        all.lastOrNull()?.let { last -> checks(last).forEach { ch -> out += Offer(ch.label + "…", "if") { addCheck(last, ch) } } }
        val common = listOf("torch.toggle", "media.now", "battery.get", "torch.get", "media.toggle", "volume.set", "timer.start", "app.open")
        common.mapNotNull(engine::verb).filter { v -> all.none { it.optString("call") == v.name } }.take(if (out.isEmpty()) 6 else 3)
            .forEach { v -> out += Offer(v.title, v.glyph) { choose(v) { add(it) } } }
        return out
    }

    private fun example(r: JSONObject) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(12f), px(10f), px(12f), px(10f))
        background = GradientDrawable().apply { cornerRadius = dp(18f); setColor(Wash.alpha(card, 0.92f)) }
        addView(ui.icon(engine.glyphOf(r), true, 38f))
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12f), 0, 0, 0)
            addView(text(r.optString("title"), 15f, look.ink, bold = true))
            addView(text(engine.says(r), 12f, look.soft).apply { maxLines = 2 })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(8f) }
        setOnClickListener {
            steps = JSONArray((r.optJSONArray("steps") ?: JSONArray()).toString())
            name.setText(r.optString("title"))
            changed()
        }
    }

    // ---- Changing the steps --------------------------------------------

    // If: pick what to check (any read whose answer has a meaning), then
    // which answer; both ways come filled in where it's clear (torch on:
    // turn it off, otherwise turn it on), as one if/else step.
    private fun addIf() {
        val reads = engine.verbs.filter { it.reads && it.fields.values.any { f -> f.optString("kind") in setOf("bool", "percent") } }
        act.ask.pick("Check what?", reads.map { it.title }) { k ->
            val v = reads[k]
            val existing = steps.objects().firstOrNull { it.optString("call") == v.name && it.optString("as").isNotEmpty() }
            val read = existing ?: JSONObject().put("call", v.name).put("with", JSONObject()).put("title", v.title).put("as", nameFor(v)).also { steps.put(it) }
            val options = checks(read)
            act.main.post { act.ask.pick("If…", options.map { it.label }, cancelled = { if (existing == null) remove(steps, read) }) { j ->
                addCheck(read, options[j], otherwise = true)
            } }
        }
    }

    private fun pick(prefer: List<JSONObject> = emptyList(), top: Boolean = false, done: (JSONObject) -> Unit) {
        val verbs = engine.verbs.filter { it.name != "app.list" && it.name != "torch.set" }
        val labels = (if (top) listOf("If… (check something first)") else emptyList()) + prefer.map { "★ " + it.optString("title") } + verbs.map { it.title + if (it.reads) "  ·  reads" else "" }
        act.ask.pick(if (prefer.isEmpty()) "Add a step" else "Then what?", labels) { k0 ->
            if (top && k0 == 0) { addIf(); return@pick }
            val k = k0 - (if (top) 1 else 0)
            if (k < prefer.size) done(JSONObject(prefer[k].toString())) else choose(verbs[k - prefer.size], done)
        }
    }

    private fun choose(v: Verb, done: (JSONObject) -> Unit) {
        ui.ask(v.title, v.params, JSONObject()) { p ->
            val st = JSONObject().put("call", v.name).put("with", p).put("title", v.would(p))
            if (v.reads) st.put("as", nameFor(v))
            done(st)
        }
    }

    // Reads get a name for later steps: torch, battery, music…
    private fun nameFor(v: Verb): String {
        val base = mapOf("media" to "music", "notification" to "notes", "app" to "apps")[v.entity] ?: v.entity
        val used = HashSet<String>().also { u -> fun walk(a: JSONArray?) { a?.objects()?.forEach { s -> s.optString("as").takeIf { it.isNotEmpty() }?.let(u::add); walk(s.optJSONArray("then")); walk(s.optJSONArray("else")) } }; walk(steps) }
        var n = base; var k = 2
        while (n in used) n = "$base${k++}"
        return n
    }

    private fun add(st: JSONObject) {
        steps.put(st)
        changed()
    }

    private fun remove(list: JSONArray, s: JSONObject) {
        val keep = list.objects().filter { it !== s }
        while (list.length() > 0) list.remove(list.length() - 1)
        keep.forEach { list.put(it) }
        changed()
    }

    private fun move(from: Int, to: Int) {
        if (from == to) return
        val l = steps.objects().toMutableList()
        l.add(to, l.removeAt(from))
        steps = JSONArray(l)
        changed()
    }

    private fun changed() {
        answers.clear(); tried = emptyList()
        refresh()
    }

    // ---- Try and keep ----------------------------------------------------

    private fun tryIt() {
        if (steps.length() == 0) { act.notice("Add a step first", null); return }
        trying = true; tried = emptyList(); showTried()
        // One that starts on an event: pretend it happened, with a sample reading.
        val ev = start?.optJSONObject("when")
        val args = if (ev != null) JSONObject().put(ev.optString("as").ifEmpty { "event" }, sample) else JSONObject()
        pretended = ev?.let { Events.of(it.optString("event"))?.said?.invoke(sample) }.orEmpty()
        val run = if (ev != null) routineSteps() else steps
        work.execute {
            val found = IdentityHashMap<JSONObject, Pair<String, String>>()
            val lines = ArrayList<Tried>()
            val r = engine.trySteps(run, args) { s, kind, v ->
                when (kind) {
                    "did" -> {
                        val vb = engine.verb(s.optString("call"))
                        val said = vb?.says(v) ?: ui.say(s.optString("call"), v)
                        found[s] = kind to said; lines += Tried("Found", said, s.optString("call"), v)
                    }
                    "held" -> { found[s] = kind to v.toString(); lines += Tried("Would", v.toString()) }
                    "yes", "no" -> { found[s] = kind to ""; if (kind == "no" && (s.optJSONArray("else")?.length() ?: 0) == 0) lines += Tried("", "So nothing more would happen") }
                }
            }
            act.main.post {
                answers.clear(); answers.putAll(found)
                trying = false
                tried = if (r.ok) lines else lines + Tried("Stopped", r.error ?: "that didn't work")
                refresh()
            }
        }
    }

    private fun showTried() {
        triedCard.removeAllViews()
        if (tried.isEmpty() && !trying) { triedCard.visibility = View.GONE; return }
        triedCard.visibility = View.VISIBLE
        triedCard.addView(text(if (trying) "TRYING" else if (pretended.isNotEmpty()) "PRETEND IT HAPPENED · NOTHING IS CHANGED" else "TRIED JUST NOW", 11f, look.accent, bold = true).apply { letterSpacing = 0.14f })
        if (pretended.isNotEmpty() && !trying) triedCard.addView(text("$pretended…", 14f, look.ink, bold = true).apply { setPadding(0, px(4f), 0, 0) })
        if (trying) triedCard.addView(casa.cassidy.boldly.kit.ResultView(act, look, Wash.colours(act.setup)).apply { loading() })
        tried.take(5).forEach { l ->
            triedCard.addView(TextView(act).apply {
                textSize = 14f; setTextColor(look.soft); setPadding(0, px(4f), 0, 0)
                text = android.text.SpannableStringBuilder().apply {
                    if (l.head.isNotEmpty()) { append(l.head, android.text.style.StyleSpan(Typeface.BOLD), 0); append(" ") }
                    append(l.text)
                }
            })
            // Anything more than a sentence (a list, a place, readings) drawn as on the result card.
            if (l.value is JSONObject || l.value is org.json.JSONArray)
                triedCard.addView(casa.cassidy.boldly.kit.ResultView(act, look, Wash.colours(act.setup)).apply { show(l.call, l.value) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6f); bottomMargin = px(4f) })
        }
    }

    private fun keep() {
        if (steps.length() == 0) { act.notice("Add a step first", null); return }
        val t = name.text.toString().trim().ifEmpty { steps.objects().firstOrNull()?.optString("title")?.ifEmpty { null } ?: "Mine" }
        val where = place
        val st = start
        val saved = routineSteps()
        if (st != null && (editing == null || engine.needs(JSONObject().put("steps", saved)).any { !it.risky })) { turnOn(t, st, saved, where, editing); return }
        work.execute {
            val was = editing
            val made = engine.save(t, saved, was, st)
            act.main.post {
                act.arrange.closeFolder()
                if (was != null) { act.reload(); act.notice("“$t” saved", null) }
                else if (where == 1) ui.place(made) else { act.addToMenu(made, t); act.notice("“$t” is in your hold menu", "Put on home" to { ui.place(made) }) }
            }
        }
    }

    // Turning on one that starts by itself: says once what it will do
    // without asking, then keeps it and allows those (never anything that
    // reaches other people: that still waits for a tap each time).
    private fun turnOn(t: String, st: JSONObject, saved: JSONArray, where: Int, over: String?) {
        val r = JSONObject().put("title", t).put("start", st).put("steps", saved)
        val acts = engine.needs(r)
        val risky = acts.filter { it.risky }
        val lines = acts.filter { !it.risky }.joinToString("\n") { "• ${it.title}" }
        val note = (if (lines.isNotEmpty()) "Each time, ${startWords().replaceFirstChar { it.lowercase() }.let { w -> if (st.has("when")) "when ${w}" else w }}, it will do this without asking:\n$lines\n\n" else "")
            .plus(if (risky.isNotEmpty()) "${risky.joinToString(", ") { it.title }} reaches other people, so it waits for your tap each time.\n\n" else "")
            .plus("Turn it off any time, from its card on home or What Boldly can do.")
        act.ask.confirm("Turn on “$t”?", note, "Turn it on") {
            work.execute {
                engine.allowAlways(r)
                val made = engine.save(t, saved, over, st)
                Starts.setOn(act, made, true)
                act.main.post {
                    act.arrange.closeFolder()
                    if (over != null) { act.reload(); act.notice("“$t” saved and on", null) }
                    else if (where == 1) ui.place(made) else { act.addToMenu(made, t); act.notice("“$t” is on. It starts by itself", "Put on home" to { ui.place(made) }) }
                }
            }
        }
    }

    // In words, handed to the person's agent app to build.
    private fun describe() = act.maker.ask(extra = if (steps.length() > 0) "\nWhat I have so far (change it as one of mine):\n```json\n${JSONObject().put("title", name.text.toString()).put("steps", steps).toString(2)}\n```\n" else "")

    // ---- Little parts ------------------------------------------------------

    private fun text(t: String, size: Float, colour: Int, bold: Boolean = false) = TextView(act).apply {
        text = t; textSize = size; setTextColor(colour)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun heading(t: String) = text(t, 11f, look.accent, bold = true).apply { letterSpacing = 0.14f; setPadding(px(6f), px(18f), 0, px(8f)) }

    private fun chip(t: String) = text(t, 13f, look.accent, bold = true).apply {
        setPadding(px(10f), px(3f), px(10f), px(3f))
        background = GradientDrawable().apply { cornerRadius = dp(10f); setColor(chipBack) }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(8f) }
    }

    private fun chips(list: List<Offer>) = HorizontalScrollView(act).apply {
        isHorizontalScrollBarEnabled = false
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            list.forEach { o ->
                addView(LinearLayout(act).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(12f), 0, px(14f), 0)
                    background = GradientDrawable().apply { cornerRadius = dp(20f); setColor(card) }
                    elevation = dp(3f)
                    addView(ImageView(act).apply { setImageDrawable(act.getDrawable(Glyphs.of(o.glyph))?.mutate()?.apply { setTint(look.accent) }) }, LinearLayout.LayoutParams(px(18f), px(18f)))
                    addView(text(o.label, 14f, look.ink, bold = true).apply { setPadding(px(8f), 0, 0, 0) })
                    setOnClickListener { o.run() }
                }, LinearLayout.LayoutParams(-2, px(40f)).apply { marginEnd = px(8f); topMargin = px(4f); bottomMargin = px(6f) })
            }
        })
    }

    private fun button(t: String, strong: Boolean, plus: Boolean = false, run: () -> Unit) = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(px(18f), 0, px(18f), 0)
        background = GradientDrawable().apply { cornerRadius = dp(24f); setColor(card) }
        elevation = dp(5f)
        if (plus) addView(ImageView(act).apply { setImageDrawable(act.getDrawable(R.drawable.g_plus)?.mutate()?.apply { setTint(look.accent) }) }, LinearLayout.LayoutParams(px(18f), px(18f)).apply { marginEnd = px(10f) })
        if (strong) addView(View(act).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(look.accent) } }, LinearLayout.LayoutParams(px(9f), px(9f)).apply { marginEnd = px(10f) })
        addView(text(t, 16f, look.ink, bold = strong))
        setOnClickListener { run() }
    }

    private fun segments(names: List<String>, chosen: Int, pick: (Int) -> Unit): View = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(px(4f), px(4f), px(4f), px(4f))
        background = GradientDrawable().apply { cornerRadius = dp(20f); setColor(Wash.blend(look.paper, look.ink, 0.06f)) }
        val views = names.mapIndexed { i, n ->
            text(n, 13f, look.ink, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, px(8f), 0, px(8f)) }.also { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        }
        fun show(k: Int) = views.forEachIndexed { i, v ->
            v.background = if (i == k) GradientDrawable().apply { cornerRadius = dp(16f); setColor(card) } else null
            v.setTextColor(if (i == k) look.ink else look.soft)
        }
        show(chosen)
        views.forEachIndexed { i, v -> v.setOnClickListener { show(i); pick(i) } }
    }
}

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

// The step cards: a line joins them; hold one to lift it and drag it to a
// new place, the others make room.
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class FlowList(context: android.content.Context, accent: Int, private val moved: (Int, Int) -> Unit) : LinearLayout(context) {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Wash.alpha(accent, 0.55f); strokeWidth = context.dp(2.5f); strokeCap = Paint.Cap.ROUND }
    private var drag: View? = null
    private var from = 0
    private var to = 0
    private var y0 = 0f

    init { setWillNotDraw(false) }

    override fun dispatchDraw(c: Canvas) {
        val x = paddingLeft + context.dp(36f)
        for (i in 0 until childCount - 1) {
            val a = getChildAt(i); val b = getChildAt(i + 1)
            if (a === drag || b === drag) continue
            c.drawLine(x, a.bottom + a.translationY + context.dp(2f), x, b.top + b.translationY - context.dp(2f), line)
        }
        super.dispatchDraw(c)
    }

    fun lift(v: View) {
        drag = v; from = indexOfChild(v); to = from; y0 = Float.NaN
        parent?.requestDisallowInterceptTouchEvent(true)
        v.animate().scaleX(1.03f).scaleY(1.03f).setDuration(120).start()
        v.elevation = context.dp(14f)
    }

    override fun onInterceptTouchEvent(e: MotionEvent) = drag != null || super.onInterceptTouchEvent(e)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val v = drag ?: return super.onTouchEvent(e)
        if (y0.isNaN()) y0 = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                v.translationY = e.y - y0
                val mid = v.top + v.translationY + v.height / 2f
                var k = 0
                for (i in 0 until childCount) { val c = getChildAt(i); if (c !== v && mid > c.top + c.height / 2f) k++ }
                if (k != to) {
                    to = k
                    val step = v.height + (v.layoutParams as MarginLayoutParams).bottomMargin.toFloat()
                    for (i in 0 until childCount) {
                        val c = getChildAt(i); if (c === v) continue
                        val shift = when { i in (from + 1)..to -> -step; i in to until from -> step; else -> 0f }
                        c.animate().translationY(shift).setDuration(140).start()
                    }
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                drag = null
                parent?.requestDisallowInterceptTouchEvent(false)
                for (i in 0 until childCount) getChildAt(i).apply { animate().cancel(); translationY = 0f; scaleX = 1f; scaleY = 1f }
                moved(from, to)
            }
        }
        return true
    }
}
