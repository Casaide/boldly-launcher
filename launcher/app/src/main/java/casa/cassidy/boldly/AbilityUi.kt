package casa.cassidy.boldly

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

// What the person sees of the engine: the Abilities sheet (yours, then the
// phone's), running one with its inputs asked for, what happened as a short
// note, Put together (a few steps saved as one of yours) and placing yours
// on home.
class AbilityUi(private val act: HomeActivity) {
    private val engine get() = act.engine
    init { act.main.post { runCatching { engine.sayer = { n, v -> say(n, v) } } } }
    private val look get() = act.setup.look
    private val work = Executors.newCachedThreadPool()

    // Runs one, asking for missing inputs first, then says what happened.
    fun run(name: String, given: JSONObject, cause: String) {
        val params = engine.verb(name)?.params.orEmpty()
        val missing = params.filter { (k, c) -> !given.has(k) && !c.contains("*") }
        if (missing.isNotEmpty()) ask(engine.title(name), params, given) { p -> go(name, p, cause) } else go(name, given, cause)
    }

    // Reads and anything run from the sheet open the result card at once;
    // one of yours tapped on home (torch on, quiet) just says what it did.
    private fun go(name: String, params: JSONObject, cause: String) {
        // One of yours that is a reading on its own shows its answer.
        engine.lone(name)?.let { (verb, with) -> card.run(verb, with, cause, title = engine.title(name)) { r -> other(verb, r) }; return }
        val v = engine.verb(name)
        if (cause == "home" && (v == null || !v.reads)) return quick(name, params, cause)
        card.run(name, params, cause) { r -> other(name, r) }
    }

    val card by lazy { ResultCard(act) }

    private fun quick(name: String, params: JSONObject, cause: String) = work.execute {
        val r = engine.run(name, params, cause)
        act.main.post { if (!other(name, r)) act.notice(if (r.ok) card.says(name, r.value) else r.error ?: "That didn't work", null) }
    }

    // Answers that need more than a card: a permission, a whole list screen.
    private fun other(name: String, r: Engine.Result): Boolean = when {
        r.denied -> true
        !r.ok && r.needs != null -> { act.requestPermissions(arrayOf(r.needs), 77); act.notice("Allow it, then tap again", null); true }
        r.ok && name == "notification.list" -> { showList("Notifications", (r.value as? JSONObject)?.optJSONArray("notifications")) { o ->
            (o.optString("title").ifEmpty { o.optString("app") }) to listOf(o.optString("app"), o.optString("text")).filter { it.isNotEmpty() }.joinToString(" · ")
        }; true }
        r.ok && name == "app.list" -> { showList("Apps", (r.value as? JSONObject)?.optJSONArray("apps")) { o -> o.optString("name") to o.optString("id") }; true }
        else -> false
    }

    // What a result means, in a few words.
    fun say(name: String, v: Any?): String {
        val o = v as? JSONObject ?: JSONObject()
        return when (name) {
            "torch.set", "torch.get" -> if (o.optBoolean("on")) "Torch on" else "Torch off"
            "battery.get" -> "Battery ${o.optInt("percent")}%" + if (o.optBoolean("charging")) ", charging" else ""
            "volume.get", "volume.set" -> "Volume ${o.optInt("level")}%"
            "timer.start" -> "Timer set for ${o.optInt("seconds") / 60} min"
            "alarm.set" -> "Alarm set for %d:%02d".format(o.optInt("hour"), o.optInt("minute"))
            "media.now" -> if (o.optBoolean("none")) "Nothing playing" else listOf(o.optString("title"), o.optString("artist")).filter { it.isNotEmpty() }.joinToString(" · ")
            "app.open" -> "Opened ${o.optString("opened")}"
            "media.toggle" -> "Play / pause"
            "media.next" -> "Next song"
            else -> card.says(name, v)
        }
    }

    // ---- The sheet ---------------------------------------------------------

    // Yours and recently used first, then one section per group, each in
    // its colour. The chips are filters: pick one or more groups to see only
    // those; the search box narrows whatever is showing.
    fun open() {
        timedCache = null
        card.close(now = true)
        val c = act
        val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, c.dp(28f).toInt()) }
        val sheet = panel("What Boldly can do", "Put together") { act.arrange.closeFolder(); compose(JSONArray(), "") }
        val scroll = ScrollView(c).apply { isVerticalScrollBarEnabled = false; addView(list) }
        var all = engine.list().list().filterIsInstance<JSONObject>()
        val search = EditText(c).apply {
            hint = "Search all ${all.size}"; textSize = 15f; isSingleLine = true
            setTextColor(look.ink); setHintTextColor(look.soft)
            background = GradientDrawable().apply { cornerRadius = c.dp(20f); setColor(Wash.alpha(look.ink, 0.06f)) }
            setPadding(c.dp(16f).toInt(), c.dp(10f).toInt(), c.dp(16f).toInt(), c.dp(10f).toInt())
        }
        sheet.addView(search, LinearLayout.LayoutParams(-1, -2).apply { val m = c.dp(18f).toInt(); setMargins(m, 0, m, c.dp(8f).toInt()) })
        sheet.addView(PlayCard(c, look).apply { setOnClickListener { act.arrange.closeFolder(); play() } },
            LinearLayout.LayoutParams(-1, -2).apply { val m = c.dp(18f).toInt(); setMargins(m, 0, m, c.dp(10f).toInt()) })
        val chips = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; setPadding(c.dp(18f).toInt(), 0, c.dp(18f).toInt(), c.dp(6f).toInt()) }
        sheet.addView(android.widget.HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        sheet.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val picked = LinkedHashSet<String>()
        fun fill(q: String) {
            list.removeAllViews()
            val hits = all.filter { q.isEmpty() || listOf("title", "summary", "name", "groupTitle").any { k -> it.optString(k).contains(q, true) } }
            if (q.isEmpty() && picked.isEmpty()) {
                val mine = hits.filter { it.optString("kind") == "routine" }
                list.addView(heading("YOURS"))
                if (mine.isEmpty()) list.addView(note("Put two or three of these together and they become one of yours, ready for home."))
                mine.forEach { list.addView(row(it)) }
                val recent = engine.recent().mapNotNull { n -> hits.firstOrNull { it.optString("name") == n && it.optString("kind") == "verb" } }
                if (recent.isNotEmpty()) { list.addView(heading("RECENTLY USED")); recent.forEach { list.addView(row(it)) } }
                // Apps that offer capabilities, off until the person has seen them.
                val waiting = engine.offers.found.filter { !engine.offers.on(it) }.partition { it.pkg == Plugins.PKG }
                if (waiting.second.isNotEmpty()) {
                    list.addView(heading("FROM YOUR APPS"))
                    waiting.second.forEach { o -> list.addView(offerRow(o)) }
                }
                // Plugins (websites and feeds), off until turned on.
                if (waiting.first.isNotEmpty()) {
                    list.addView(heading("PLUGINS"))
                    waiting.first.forEach { o -> list.addView(offerRow(o)) }
                }
            }
            engine.allGroups().filter { picked.isEmpty() || it.id in picked }.forEach { g ->
                val rows = hits.filter { it.optString("group") == g.id && (it.optString("kind") == "verb" || q.isNotEmpty() || picked.isNotEmpty()) && it.optString("name") != "torch.set" }
                if (rows.isEmpty()) return@forEach
                list.addView(heading(g.title.uppercase(), android.graphics.Color.parseColor(g.colour)))
                rows.forEach { list.addView(row(it)) }
            }
            if ("yours" in picked && q.isEmpty() && hits.none { it.optString("kind") == "routine" }) list.addView(note("Put two or three of these together and they become one of yours, ready for home."))
            // Boldly's own packs, each with its switch: all of them on the
            // plain list, and any a search finds (by name or by what's in it).
            val packs = engine.packs.all.filter { p ->
                if (q.isEmpty()) picked.isEmpty()
                else p.title.contains(q, true) || p.line.contains(q, true) || engine.packVerbs(p.id).any { v -> v.title.contains(q, true) || v.summary.contains(q, true) }
            }
            if (packs.isNotEmpty()) {
                list.addView(heading("BUILT IN"))
                packs.forEach { p -> list.addView(packRow(p) { all = engine.list().list().filterIsInstance<JSONObject>(); fill(search.text.toString().trim()) }) }
            }
            if (hits.isEmpty() && packs.isEmpty()) list.addView(note("Nothing called that. Try Put together, or ask ${act.agentName()} there to build it."))
        }
        engine.allGroups().forEach { g ->
            val col = android.graphics.Color.parseColor(g.colour)
            chips.addView(TextView(c).apply {
                text = g.title; textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(c.dp(12f).toInt(), c.dp(6f).toInt(), c.dp(12f).toInt(), c.dp(6f).toInt())
                val bg = GradientDrawable().apply { cornerRadius = c.dp(16f) }
                background = bg
                fun paint() {
                    val on = g.id in picked
                    setTextColor(if (on) android.graphics.Color.WHITE else col)
                    bg.setColor(if (on) col else Wash.alpha(col, 0.14f))
                }
                paint()
                setOnClickListener { if (!picked.remove(g.id)) picked += g.id; paint(); fill(search.text.toString().trim()); scroll.scrollTo(0, 0) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = c.dp(8f).toInt() })
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) { fill(e.toString().trim()) }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
        })
        fill("")
        act.arrange.openSheet(scrim(sheet))
    }

    private fun scrim(sheet: View) = SwipeScrim(act) { act.arrange.closeFolder() }.apply {
        setBackgroundColor(0x40101626)
        addView(sheet, FrameLayout.LayoutParams(-1, (act.resources.displayMetrics.heightPixels * 0.78f).toInt(), Gravity.BOTTOM))
    }

    private fun panel(title: String, action: String?, onAction: () -> Unit) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        background = Wash.panel(act, look, Wash.colours(act.setup), act.dp(28f))
        elevation = act.dp(12f)
        setPadding(0, act.dp(18f).toInt(), 0, 0)
        isClickable = true
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(act.dp(22f).toInt(), 0, act.dp(16f).toInt(), act.dp(8f).toInt())
            addView(TextView(act).apply {
                text = title; textSize = 22f; setTextColor(look.ink)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (action != null) addView(pill(action, true, onAction))
        })
    }

    private fun pill(t: String, filled: Boolean, run: () -> Unit) = TextView(act).apply {
        text = t; textSize = 14f; gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (filled) look.paper else look.accent)
        val p = act.dp(14f).toInt(); setPadding(p, act.dp(8f).toInt(), p, act.dp(8f).toInt())
        background = GradientDrawable().apply { cornerRadius = act.dp(20f); setColor(if (filled) look.accent else Wash.alpha(look.accent, 0.12f)) }
        setOnClickListener { run() }
    }

    private fun heading(t: String, colour: Int = look.soft) = TextView(act).apply {
        text = t; textSize = 11f; letterSpacing = 0.14f; setTextColor(colour)
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setPadding(act.dp(22f).toInt(), act.dp(14f).toInt(), 0, act.dp(4f).toInt())
    }

    private fun note(t: String) = TextView(act).apply {
        text = t; textSize = 14f; setTextColor(look.soft)
        setPadding(act.dp(22f).toInt(), act.dp(4f).toInt(), act.dp(22f).toInt(), act.dp(6f).toInt())
    }

    fun icon(glyph: String, routine: Boolean, size: Float, colour: Int = look.accent): View = ImageView(act).apply {
        val s = act.dp(size).toInt()
        val g = act.getDrawable(Glyphs.of(glyph))!!.mutate()
        if (routine) {
            g.setTint(0xFFFFFFFF.toInt())
            background = GradientDrawable(GradientDrawable.Orientation.BL_TR, Wash.colours(act.setup)).apply { cornerRadius = s * 0.3f }
        } else {
            g.setTint(colour)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (look.dark) Wash.blend(0xFF1C2547.toInt(), colour, 0.2f) else Wash.blend(0xFFFFFFFF.toInt(), colour, 0.11f))
                setStroke(act.dp(1.5f).toInt(), colour)
            }
        }
        setImageDrawable(g)
        val p = (s * 0.24f).toInt(); setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(s, s)
    }

    // One built-in pack: what it is, and On or Off. Tapping switches it.
    private fun packRow(p: Packs.Pack, refill: () -> Unit): View = LinearLayout(act).apply {
        val on = engine.packs.on(p.id)
        val col = android.graphics.Color.parseColor(p.colour)
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        minimumHeight = act.dp(60f).toInt()
        setPadding(act.dp(18f).toInt(), act.dp(6f).toInt(), act.dp(18f).toInt(), act.dp(6f).toInt())
        background = RippleDrawable(ColorStateList.valueOf(Wash.alpha(look.ink, 0.10f)), null, GradientDrawable().apply { setColor(-1) })
        addView(icon(engine.packVerbs(p.id).firstOrNull()?.glyph ?: "routine", false, 40f, col).apply { alpha = if (on) 1f else 0.5f })
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(act.dp(14f).toInt(), 0, act.dp(8f).toInt(), 0)
            addView(TextView(act).apply { text = p.title; textSize = 16f; setTextColor(if (on) look.ink else look.soft); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
            addView(TextView(act).apply { text = p.line; textSize = 13f; setTextColor(look.soft) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(act).apply {
            text = if (on) "On" else "Off"; textSize = 13f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (on) 0xFFFFFFFF.toInt() else look.soft)
            minWidth = act.dp(52f).toInt()
            setPadding(act.dp(12f).toInt(), act.dp(6f).toInt(), act.dp(12f).toInt(), act.dp(6f).toInt())
            background = GradientDrawable().apply { cornerRadius = act.dp(16f); setColor(if (on) col else Wash.alpha(look.ink, 0.08f)) }
        })
        setOnClickListener { act.setPack(p.id, !on, "What Boldly can do", refill) }
    }

    private fun offerRow(o: Offers.Offer): View = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        minimumHeight = act.dp(60f).toInt()
        setPadding(act.dp(18f).toInt(), act.dp(6f).toInt(), act.dp(18f).toInt(), act.dp(6f).toInt())
        act.store.resolve(o.pkg)?.let { a -> act.icons[a]?.let { b -> addView(android.widget.ImageView(act).apply { setImageBitmap(b) }, LinearLayout.LayoutParams(act.dp(40f).toInt(), act.dp(40f).toInt())) } }
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(act.dp(14f).toInt(), 0, act.dp(8f).toInt(), 0)
            addView(TextView(act).apply { text = o.label; textSize = 16f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
            addView(TextView(act).apply { text = when { o.problem.isNotEmpty() -> "Can't be used: ${o.problem}"; engine.offers.changed(o) -> if (o.plugin.isNotEmpty()) "Changed since you turned it on · see it again" else "Changed what it offers · see it again"; else -> "Adds ${o.verbs.length()} things Boldly can do" } ; textSize = 13f; setTextColor(look.soft) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(TextView(act).apply { text = "Look"; textSize = 14f; setTextColor(look.accent); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
        setOnClickListener { approve(o) }
    }

    // What an app offers, before any of it is on: its certificate, every
    // verb with what it does and how it asks.
    fun approve(o: Offers.Offer) {
        if (o.problem.isNotEmpty()) { act.ask.confirm("${o.label} can't be used yet", "Boldly couldn't read it: ${o.problem}.\nFix it in ${act.store.resolve(o.pkg)?.label ?: "its app"}, and Boldly reads it again by itself.", "OK") {}; return }
        val lines = o.verbs.keys().asSequence().map { k ->
            val v = o.verbs.optJSONObject(k)
            val how = when { v?.optString("role") == "send" -> "reaches other people · asks every time"; v?.optString("role") == "private" -> "your own messages · asks"; v?.optString("tier") == "act" -> "does something · asks"; else -> "reads" }
            "• ${v?.optString("title", k) ?: k}  ($how)"
        }.joinToString("\n")
        // A plugin has no signature: say where its files are and every site it reaches instead.
        val plugin = o.pkg == Plugins.PKG
        val who = if (plugin) "A plugin from ${o.file.optString("from")}. It reaches ${o.file.optJSONArray("reaches")?.let { r -> (0 until r.length()).joinToString(", ") { r.optString(it) } }} and nothing else." +
            (if (o.file.has("site")) "\nYou'll sign in on the site next, once." else "") else "Signed by ${o.cert.take(23)}…"
        act.ask.confirm("Use ${o.label} in Boldly?", "${o.label} offers:\n$lines\n\n$who\nNothing runs until you use it, and you can turn it off here.", "Turn on") {
            engine.offers.turnOn(o); engine.refreshOffers(); act.arrange.closeFolder(); act.notice("What ${o.label} offers is in What Boldly can do", null)
            if (plugin && o.file.has("site")) SiteActivity.open(act, o.plugin)
        }
    }

    private fun row(o: JSONObject): View {
        val name = o.optString("name")
        val routine = o.optString("kind") == "routine"
        // One that starts by itself: when, last run, and its switch.
        val every = if (routine) timed()[name] else null
        return LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = act.dp(60f).toInt()
            setPadding(act.dp(18f).toInt(), act.dp(6f).toInt(), act.dp(18f).toInt(), act.dp(6f).toInt())
            background = RippleDrawable(ColorStateList.valueOf(Wash.alpha(look.ink, 0.10f)), null, GradientDrawable().apply { setColor(-1) })
            addView(icon(o.optString("glyph"), routine, 40f, o.optString("colour").takeIf { it.isNotEmpty() }?.let { android.graphics.Color.parseColor(it) } ?: look.accent))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(act.dp(14f).toInt(), 0, act.dp(8f).toInt(), 0)
                addView(TextView(act).apply { text = o.optString("title"); textSize = 16f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
                addView(TextView(act).apply { text = every?.optString("says")?.ifEmpty { null } ?: o.optString("summary"); textSize = 13f; setTextColor(look.soft); maxLines = 2; if (text.isNullOrEmpty()) visibility = View.GONE })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            // Yours: change it, one tap away.
            if (routine) addView(android.widget.ImageView(act).apply {
                setImageDrawable(act.getDrawable(R.drawable.g_edit)?.mutate()?.apply { setTint(look.accent) }); contentDescription = "Change it"
                setPadding(act.dp(10f).toInt(), act.dp(10f).toInt(), act.dp(10f).toInt(), act.dp(10f).toInt())
                setOnClickListener { act.arrange.closeFolder(); edit(name) }
            }, LinearLayout.LayoutParams(act.dp(42f).toInt(), act.dp(42f).toInt()))
            if (every != null) addView(android.widget.Switch(act).apply {
                isChecked = every.optBoolean("on"); contentDescription = "Starts by itself"
                setOnCheckedChangeListener { _, on -> Starts.setOn(act, name, on); timedCache = null; act.notice(if (on) "“${o.optString("title")}” starts by itself again" else "“${o.optString("title")}” won't start by itself", null) }
            }) else addView(TextView(act).apply {
                text = if (o.optString("tier") == "read") "reads" else "acts"
                textSize = 12f; setTextColor(if (o.optString("tier") == "read") look.soft else look.accent)
            })
            if (o.optString("kind") == "view") {
                setOnClickListener { act.arrange.closeFolder(); act.openTile(name) }
                setOnLongClickListener { act.arrange.closeFolder(); place(name.removePrefix("view:"), view = true); true }
            } else {
                // Yours: a tap offers Run, Change it and the rest; the phone's own run.
                if (routine) setOnClickListener { v -> hold(name, true, v) } else setOnClickListener { act.arrange.closeFolder(); run(name, JSONObject(), "menu") }
                setOnLongClickListener { v -> hold(name, routine, v); true }
            }
        }
    }

    private var timedCache: Map<String, JSONObject>? = null
    fun timed(fresh: Boolean = false): Map<String, JSONObject> = timedCache.takeUnless { fresh } ?: runCatching { Starts.list(act).let { a -> (0 until a.length()).associate { a.getJSONObject(it).let { o -> o.optString("name") to o } } } }.getOrDefault(emptyMap()).also { timedCache = it }

    private fun hold(name: String, routine: Boolean, v: View) {
        val loc = IntArray(2).also { v.getLocationOnScreen(it) }
        val r = Rect(loc[0] + v.width / 2, loc[1], loc[0] + v.width / 2, loc[1] + v.height)
        val items = buildList {
            if (routine) add(MenuItem("Run it now", act.menu.mark(R.drawable.g_play)) { act.arrange.closeFolder(); run(name, JSONObject(), "menu") })
            if (routine) add(MenuItem("Change it", act.menu.mark(R.drawable.g_edit), "In the Playground") { act.arrange.closeFolder(); edit(name) })
            add(MenuItem("Put on home", act.menu.mark(R.drawable.g_home)) { putOnHome(name) })
            add(MenuItem("Try it", act.menu.mark(R.drawable.g_play), "Reads for real, does nothing") { tryIt(name) })
            if (routine) add(MenuItem("See the code", act.menu.mark(R.drawable.g_code)) { act.arrange.closeFolder(); act.code.open(engine.title(name), "routine", name) })
            if (routine) add(MenuItem("Delete", act.menu.mark(R.drawable.g_remove), "Gone from everywhere, with Undo") { act.deleteRoutine(name, engine.title(name)) })
            if (routine) timed()[name]?.let { e -> val on = e.optBoolean("on"); add(MenuItem(if (on) "Stop starting by itself" else "Start by itself again", act.menu.mark(R.drawable.g_timer), e.optString("says")) { Starts.setOn(act, name, !on); timedCache = null }) }
            if (routine) add(if (act.inAllApps(name)) MenuItem("Hide from All apps", act.menu.mark(R.drawable.g_app)) { act.showInAllApps(name, false) } else MenuItem("Show in All apps", act.menu.mark(R.drawable.g_app)) { act.showInAllApps(name, true) })
            if (!routine) add(MenuItem("Use in Put together", act.menu.mark(R.drawable.g_routine)) { act.arrange.closeFolder(); compose(JSONArray(), "", first = name) })
            engine.offers.offerOf(name.substringBefore('.'))?.takeIf { it.file.has("site") }?.let { o -> add(MenuItem("Open ${o.label}", act.menu.mark(R.drawable.g_net), "Sign in, or use the site") { act.arrange.closeFolder(); SiteActivity.open(act, o.plugin) }) }
            engine.offers.offerOf(name.substringBefore('.'))?.let { o -> add(MenuItem("Turn off ${o.label}", act.menu.mark(R.drawable.g_remove), "Everything it added") { engine.offers.turnOff(o); engine.refreshOffers(); act.arrange.closeFolder() }) }
            if (engine.allowance(name) != null) add(MenuItem("Ask me again", act.menu.mark(R.drawable.g_undo)) { engine.forget(name) })
        }
        act.menu.show(act.stage, r, engine.title(name), items)
    }

    // Placing one of the phone's own on home makes it one of yours first.
    fun putOnHome(name: String) {
        val verb = engine.verb(name)
        // A reading (or one of yours that is just a reading) goes on as a widget showing its answer.
        engine.lone(name)?.let { (call, with) -> act.addReading(call, with, "", engine.title(name)); act.arrange.closeFolder(); return }
        if (verb != null && verb.reads && !name.endsWith(".watch")) { ask(verb.title, verb.params, JSONObject()) { p -> act.arrange.closeFolder(); act.addReading(name, p, "", verb.would(p)) }; return }
        if (verb == null) { place(name); return }
        ask(verb.title, verb.params, JSONObject()) { p ->
            work.execute {
                val made = engine.save(verb.would(p), JSONArray().put(JSONObject().put("call", name).put("with", p)))
                act.main.post { place(made) }
            }
        }
    }

    fun place(routine: String, view: Boolean = false) {
        act.arrange.closeFolder()
        act.arrange.insert(JSONObject().put(if (view) "view" else "routine", routine), act.arrange.homeSize())
        act.notice("On your home screen", null)
    }

    private fun tryIt(name: String) = work.execute {
        val r = engine.tryIt(name, JSONObject(), "menu")
        val held = r.held?.list()?.filterIsInstance<JSONObject>()?.map { it.optString("title") }.orEmpty()
        act.main.post {
            act.notice(when {
                !r.ok -> r.error ?: "That didn't work"
                held.isNotEmpty() -> "Would: " + held.joinToString(", then ")
                else -> say(name, r.value)
            }, null)
        }
    }

    private fun showList(title: String, items: JSONArray?, line: (JSONObject) -> Pair<String, String>) {
        val list = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, act.dp(28f).toInt()) }
        val rows = items?.list()?.filterIsInstance<JSONObject>().orEmpty()
        if (rows.isEmpty()) list.addView(note("Nothing here right now."))
        rows.forEach { o ->
            val (a, b) = line(o)
            list.addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(act.dp(22f).toInt(), act.dp(8f).toInt(), act.dp(22f).toInt(), act.dp(8f).toInt())
                addView(TextView(act).apply { text = a; textSize = 16f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
                if (b.isNotEmpty()) addView(TextView(act).apply { text = b; textSize = 13f; setTextColor(look.soft); maxLines = 3 })
            })
        }
        val sheet = panel(title, null) {}
        sheet.addView(ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        act.arrange.openSheet(scrim(sheet))
    }

    // ---- Inputs ------------------------------------------------------------

    // Asks for a verb's inputs: a switch for yes/no, numbers, words, a list
    // of apps for "app". Defaults ("*5") come filled in.
    fun ask(title: String, params: Map<String, String>, given: JSONObject, change: Boolean = false, done: (JSONObject) -> Unit) {
        if (params.isEmpty()) { done(JSONObject(given.toString())); return }
        if (params.size == 1 && params.keys.first() == "app" && !given.has("app")) {
            val apps = engine.store.apps.sortedBy { it.label.lowercase() }
            act.ask.pick(title, apps.map { it.label }) { i -> done(JSONObject(given.toString()).put("app", apps[i].pkg)) }
            return
        }
        val choices = params.entries.singleOrNull()?.takeIf { change || !given.has(it.key) }?.let { (k, c) -> Regex("^\\s*\"[^\"]+\"(\\s*\\|\\s*\"[^\"]+\")+\\s*$").takeIf { it.matches(c) }?.let { k to Regex("\"([^\"]+)\"").findAll(c).map { m -> m.groupValues[1] }.toList() } }
        if (choices != null) {
            act.ask.pick(title, choices.second.map { it.replaceFirstChar { c -> c.uppercase() } }) { i -> done(JSONObject(given.toString()).put(choices.first, choices.second[i])) }
            return
        }
        val fields = LinkedHashMap<String, View>()
        val form = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 0)
        }
        params.forEach { (k, c) ->
            val def = Regex("\\|\\s*\\*\\s*(\"[^\"]*\"|[^|&\\s]+)").find(c)?.groupValues?.get(1)?.trim('"')
            val v: View = when {
                c.startsWith("bool") -> Switch(act).apply { text = words(k); isChecked = given.optBoolean(k, true) }
                c.startsWith("int") || c.startsWith("number") -> EditText(act).apply {
                    background = act.ask.field("").background; setPadding(act.dp(16f).toInt(), act.dp(14f).toInt(), act.dp(16f).toInt(), act.dp(14f).toInt()); setTextColor(look.ink); setHintTextColor(look.soft)
                    hint = words(k); inputType = InputType.TYPE_CLASS_NUMBER or (if (c.startsWith("number")) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
                    setText(given.opt(k)?.toString() ?: def ?: "")
                }
                else -> act.ask.field(words(k), given.optString(k, def ?: ""))
            }
            if (given.has(k) && v !is Switch && !change) return@forEach
            fields[k] = v
            form.addView(v)
        }
        if (fields.isEmpty()) { done(JSONObject(given.toString())); return }
        act.ask.form(title, form, "Done") {
                val p = JSONObject(given.toString())
                fields.forEach { (k, v) ->
                    val c = params[k] ?: ""
                    when (v) {
                        is Switch -> p.put(k, v.isChecked)
                        is EditText -> { if (change) p.remove(k); v.text.toString().trim().takeIf { it.isNotEmpty() }?.let { t ->
                            p.put(k, if (c.startsWith("int")) t.toIntOrNull() ?: 0 else if (c.startsWith("number")) t.toDoubleOrNull() ?: 0.0 else t)
                        } }
                    }
                }
                done(p)
            }
    }

    private fun words(k: String) = mapOf("on" to "On", "minutes" to "Minutes", "hour" to "Hour (0–23)", "minute" to "Minute", "level" to "Level (0–100)", "label" to "Label (optional)", "app" to "App")[k] ?: k

    fun dialogTheme() = theme()
    private fun theme() = if (look.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert

    // ---- Put together ----------------------------------------------------

    private val composer by lazy { Composer(act, this) }
    private val playground by lazy { Playground(act, this) }

    // The Playground: the same routines, built from live blocks.
    fun play(steps: JSONArray = JSONArray(), title: String = "") = playground.open(steps, title)
    fun playEdit(name: String) { val r = engine.routine(name) ?: return; playground.open(r.optJSONArray("steps") ?: JSONArray(), r.optString("title", name), name, r.optJSONObject("start")) }

    // Put together, starting empty or with one ability as its first step.
    // One of yours, opened again to change it; saving keeps its file.
    fun edit(name: String) {
        val r = engine.routine(name) ?: return
        playground.open(r.optJSONArray("steps") ?: JSONArray(), r.optString("title", name), name, r.optJSONObject("start"))
    }

    fun compose(steps: JSONArray, title: String, first: String? = null) {
        val v = first?.let(engine::verb)
        if (v == null) { composer.open(steps, title); return }
        ask(v.title, v.params, JSONObject()) { p ->
            val st = step(v, p)
            if (v.reads) st.put("as", v.entity.let { mapOf("media" to "music")[it] ?: it })
            composer.open(JSONArray().put(st), title)
        }
    }

    private fun step(v: Verb, p: JSONObject) = JSONObject().put("call", v.name).put("with", p).put("title", v.would(p))

}
