package casa.cassidy.boldly

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File

// See the code: the files an app, routine or widget is made of, one tab per
// file, coloured, comments readable. Edit right here; Try it checks the
// file and writes it (Undo puts it back). Copy, Share, Make a copy, Give to
// your agent. Paths are relative to the Boldly folder.
class Code(private val act: HomeActivity) {
    private val look get() = act.setup.look
    private var shown: View? = null
    private fun px(v: Float) = act.dp(v).toInt()

    val showing get() = shown != null

    // Everything an item is made of, from what home.json calls it.
    fun filesOf(kind: String, name: String): List<String> = when (kind) {
        "app" -> File(act.folder.dir, "apps/$name").walkTopDown().filter { it.isFile && !it.name.startsWith(".") }
            .map { it.relativeTo(act.folder.dir).path }.sortedBy { if (it.endsWith("/app.cue") || it.endsWith("/app.json")) "" else it }.toList()
        "routine" -> listOf("routines/$name.cue")
        "widget" -> listOf(act.folder.file("widgets/$name").relativeTo(act.folder.dir).path)
        else -> listOf(name)
    }

    fun open(title: String, kind: String, name: String) {
        // Boldly's own files (home, menu, widgets…) show as .cue: a .json from
        // before is shown as CUE and becomes .cue only when it's changed.
        fun own(f: String) = !f.startsWith("apps/") && !f.startsWith("routines/")
        val files = filesOf(kind, name).map { if (own(it)) stem(it) + ".cue" else it }
            .filter { (if (own(it)) act.folder.file(it) else File(act.folder.dir, it)).exists() }
        if (files.isEmpty()) { act.notice("No files for $title yet", null); return }
        close(now = true)
        var at = 0
        var editing = false
        // Routines show in Subroutine's syntax; their files keep the stored form.
        val cat = act.engine.syntax
        fun routine(f: String) = f.startsWith("routines/")
        fun shown(f: String) = runCatching { (if (own(f)) act.folder.file(f) else File(act.folder.dir, f)).readText() }.getOrDefault("").let { t ->
            when {
                routine(f) -> RoutineText.show(cat, t)
                own(f) && act.folder.file(f).name.endsWith(".json") -> runCatching { Cue.write(Cue.parse(t), Cue.notes(t)) }.getOrDefault(t)
                else -> t
            }
        }
        val texts = files.associateWith { shown(it) }.toMutableMap()
        val orig = texts.toMap().toMutableMap()

        val root = FrameLayout(act).apply { setBackgroundColor(look.paper); isClickable = true }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, i ->
            val b = i.getInsets(WindowInsets.Type.systemBars()); val ime = i.getInsets(WindowInsets.Type.ime()).bottom
            col.setPadding(0, b.top, 0, maxOf(b.bottom, ime)); i
        }
        // Heading: back, CODE label, title.
        col.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(8f), px(6f), px(18f), px(4f))
            addView(ImageView(act).apply { setImageDrawable(act.getDrawable(R.drawable.g_left)?.mutate()?.apply { setTint(look.ink) }); setPadding(px(12f), px(12f), px(12f), px(12f)); contentDescription = "Back"; setOnClickListener { close() } }, LinearLayout.LayoutParams(px(48f), px(48f)))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                addView(text("THE CODE", 11f, look.accent, true).apply { letterSpacing = 0.14f })
                addView(text(title, 20f, look.ink, true))
            })
        })
        // Tabs only when there's more than one file; the title already names it.
        val tabs = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(18f), px(4f), px(18f), px(8f)) }
        if (files.size > 1) col.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(tabs) })
        val editor = EditText(act).apply {
            typeface = Typeface.MONOSPACE; textSize = 13f; setTextColor(look.ink); gravity = Gravity.TOP or Gravity.START
            setHorizontallyScrolling(false); background = null; setPadding(px(16f), px(14f), px(16f), px(14f))
            // Tapping the code starts editing right there, cursor and keyboard up.
            isFocusable = true; isFocusableInTouchMode = true
            // Code, not prose: no spell check, suggestions or autocorrect, and
            // nothing for password managers to fill. Still plain text, so any
            // keyboard types into it as usual.
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        val card = Glide(act).apply {
            addView(editor)
            background = GradientDrawable().apply { cornerRadius = act.dp(22f); setColor(look.card) }
        }
        col.addView(card, LinearLayout.LayoutParams(-1, 0, 1f).apply { val m = px(14f); setMargins(m, 0, m, px(10f)) })
        val note = text("", 13f, look.soft).apply { setPadding(px(20f), 0, px(20f), px(6f)) }
        col.addView(note)
        val bar = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; setPadding(px(14f), 0, px(14f), px(12f)) }
        col.addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(bar) })

        var painting = false
        lateinit var refresh: () -> Unit
        lateinit var show: (Int) -> Unit
        fun dirty() = texts.any { (f, t) -> (if (f == files[at] && editing) editor.text.toString() else t) != orig[f] }
        fun keyboard(up: Boolean) {
            val im = act.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            if (up) { editor.requestFocus(); im.showSoftInput(editor, 0) } else { im.hideSoftInputFromWindow(editor.windowToken, 0); editor.clearFocus() }
        }
        editor.setOnFocusChangeListener { _, has -> if (has && !editing) { editing = true; refresh() } }
        fun stopEditing() { editing = false; keyboard(false); note.setTextColor(look.soft); refresh() }
        fun bad(msg: String) { note.text = msg; note.setTextColor(0xFFE0603A.toInt()) }
        // Checks and writes what changed. True when it's saved (or nothing changed).
        fun save(): Boolean {
            // What's on screen is what gets saved, whatever the keyboard did.
            texts[files[at]] = editor.text.toString()
            val changed = try {
                files.filter { f -> texts[f] != orig[f] }.associateWith { f ->
                    if (!routine(f)) texts[f].orEmpty()
                    else Cue.write(RoutineText.read(cat, texts[f].orEmpty(), f.removePrefix("routines/").removeSuffix(".cue"), runCatching { Cue.loose(File(act.folder.dir, f).readText()) }.getOrNull()))
                }
            } catch (e: Syntax.Bad) {
                bad(e.message.orEmpty())
                if (e.start <= editor.text.length) { editor.requestFocus(); editor.setSelection(minOf(e.start, editor.text.length), minOf(e.end, editor.text.length)) }
                return false
            }
            if (changed.isEmpty()) return true
            val result = act.folder.applyAll(changed, "Changed $title in the code")
            result.values.filterNotNull().firstOrNull()?.let { m ->
                bad(m)
                Regex("line (\\d+)").find(m)?.groupValues?.get(1)?.toIntOrNull()?.let { n ->
                    val l = editor.layout
                    if (l != null && n - 1 < l.lineCount) { editor.requestFocus(); editor.setSelection(l.getLineStart(n - 1), l.getLineEnd(n - 1)) }
                }
                return false
            }
            // Keeps the person's own text on screen: comments and layout stay as typed.
            changed.keys.forEach { f -> orig[f] = texts[f].orEmpty() }
            act.reload(); act.notice("Saved", "Undo" to { act.undoLast() })
            return true
        }
        unsaved = ::dirty
        fun discard() { files.forEach { texts[it] = shown(it); orig[it] = texts[it].orEmpty() }; stopEditing(); show(at) }
        leave = { done ->
            if (!dirty()) done()
            else act.ask.confirm("Save your changes?", "You changed ${if (files.size > 1) "these files" else files[0].substringAfterLast('/')} and haven't saved.", "Save", "Discard" to { discard(); done() }, "Keep editing") { if (save()) done() else stopEditing() }
        }
        show = { i ->
            at = i; painting = true
            try { editor.setText(texts[files[i]]); paint(editor.text, routine(files[i])) } finally { painting = false }
            note.setTextColor(look.soft)
            note.text = when { routine(files[i]) -> "One step a line, in Subroutine. Tap the code to change it."; else -> "Comments start with //. Tap the code to change it." }
            refresh()
        }
        refresh = {
            tabs.removeAllViews()
            files.forEachIndexed { i, f ->
                tabs.addView(text(f.substringAfterLast('/'), 14f, if (i == at) 0xFFFFFFFF.toInt() else look.accent, true).apply {
                    setPadding(px(14f), px(8f), px(14f), px(8f))
                    background = GradientDrawable().apply { cornerRadius = act.dp(18f); setColor(if (i == at) look.accent else Wash.alpha(look.accent, 0.12f)) }
                    layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8f) }
                    setOnClickListener { show(i) }
                })
            }
            bar.removeAllViews()
            if (!editing) {
                bar.addView(chip("Edit", true) { editing = true; keyboard(true); refresh() })
                bar.addView(chip("Copy") { copy(texts[files[at]].orEmpty(), files[at]) })
                bar.addView(chip("Share") { share(files.joinToString("\n\n") { block(it, texts[it].orEmpty()) }, title) })
                if (kind == "app" || kind == "routine") bar.addView(chip("Make a copy") { close(); act.copyOf(kind, name, title) })
                bar.addView(chip("Give to ${act.agentName()}") {
                    act.askAgent("This is $title in my Boldly launcher. Help me change it, and send changed files back in the same blocks.\n\n" + files.joinToString("\n\n") { block(it, texts[it].orEmpty()) }, "Give to ${act.agentName()}")
                })
            } else {
                // Save is the filled button, dimmed until something changes.
                val on = dirty()
                bar.addView(chip("Save", true) { if (save()) { stopEditing() } }.apply { isEnabled = on; alpha = if (on) 1f else 0.4f })
                bar.addView(chip("Cancel") { discard() })
                // Things that can run also get Try it: saves, then runs.
                if (kind == "routine" || kind == "app") bar.addView(chip("Try it") {
                    if (!save()) return@chip
                    stopEditing()
                    if (kind == "routine") act.runAbility(name, org.json.JSONObject(), "code") else { close(now = true); act.openTile("view:$name") }
                })
            }
        }
        editor.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable) {
                if (painting) return
                val was = texts.any { (f, t) -> t != orig[f] }
                texts[files[at]] = s.toString(); painting = true
                try { paint(s, routine(files[at])) } finally { painting = false }
                if (!editing || was != texts.any { (f, t) -> t != orig[f] }) { editing = true; refresh() }
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        show(0)
        act.stage.addView(root, FrameLayout.LayoutParams(-1, -1))
        // The page holds focus, so the code isn't in edit mode until tapped.
        root.isFocusableInTouchMode = true; root.requestFocus()
        root.requestApplyInsets()
        root.alpha = 0f; root.animate().alpha(1f).setDuration(200).start()
        shown = root
    }

    // Set while a file is open: asks Save or Discard first when there are changes.
    private var leave: ((() -> Unit) -> Unit)? = null
    var unsaved: () -> Boolean = { false }
        private set

    // Back: leaves the code, asking first when there are unsaved changes.
    fun back() { val l = leave; if (l == null) close() else l { close() } }

    fun close(now: Boolean = false) {
        val v = shown ?: return
        leave = null; unsaved = { false }
        shown = null
        act.currentFocus?.let { act.getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0) }
        if (now) act.stage.removeView(v) else v.animate().alpha(0f).setDuration(150).withEndAction { act.stage.removeView(v) }.start()
    }

    // A read-only coloured view of some text, for Put together's Code switch.
    fun view(text: String, routine: Boolean = false): View = TextView(act).apply {
        typeface = Typeface.MONOSPACE; textSize = 12f; setTextColor(look.ink); setTextIsSelectable(true)
        setPadding(px(16f), px(14f), px(16f), px(14f))
        background = GradientDrawable().apply { cornerRadius = act.dp(18f); setColor(look.card) }
        val s = android.text.SpannableString(text); paint(s, routine); setText(s, TextView.BufferType.SPANNABLE)
    }

    private fun block(path: String, t: String) = "<!-- boldly:file $path -->\n```${if (path.startsWith("routines/")) "subroutine" else if (path.endsWith(".cue")) "cue" else "json"}\n${t.trimEnd()}\n```"

    private fun copy(t: String, label: String) {
        act.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, t))
        act.notice("Copied", null)
    }

    private fun share(t: String, title: String) = runCatching {
        act.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t).putExtra(Intent.EXTRA_SUBJECT, title), title))
    }

    // ---- Colours (the same as Boldly Terminal) ---------------------------

    private fun c(hex: Int) = if (look.dark) Wash.blend(hex, 0xFFFFFFFF.toInt(), 0.2f) else hex
    private val KEY = Regex("(\"[^\"\\n]*\"|[A-Za-z_][\\w-]*)(?=\\s*:)")
    private val STR = Regex("\"(?:[^\"\\\\\\n]|\\\\.)*\"")
    private val NUM = Regex("(?<![\\w\"])(-?\\d+(?:\\.\\d+)?|true|false|null)(?![\\w\"])")
    private val COMMENT = Regex("//[^\\n]*")

    fun paint(s: Spannable, routine: Boolean = false) {
        s.getSpans(0, s.length, ForegroundColorSpan::class.java).forEach { s.removeSpan(it) }
        s.getSpans(0, s.length, StyleSpan::class.java).forEach { s.removeSpan(it) }
        // Spell-check marks a keyboard left behind.
        s.getSpans(0, s.length, android.text.style.SuggestionSpan::class.java).forEach { s.removeSpan(it) }
        val t = s.toString()
        fun span(r: IntRange, colour: Int) = s.setSpan(ForegroundColorSpan(colour), r.first, r.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (routine) {
            // Subroutine's parts, coloured as Terminal colours them.
            for ((a, b, part) in Syntax.parts(t)) span(a until b, when (part) {
                Syntax.Part.VERB -> c(0xFF1F6CC4.toInt())
                Syntax.Part.OWN -> c(0xFF0E9AA7.toInt())
                Syntax.Part.FLOW -> c(0xFFB0527A.toInt())
                Syntax.Part.LABEL -> c(0xFF7B5CE6.toInt())
                Syntax.Part.NAME, Syntax.Part.REF -> c(0xFFC7791E.toInt())
                Syntax.Part.STR -> c(0xFF1E9F6F.toInt())
                Syntax.Part.LIT -> c(0xFFE0603A.toInt())
                Syntax.Part.PUNCT -> Wash.alpha(look.ink, 0.6f)
            })
            COMMENT.findAll(t).forEach { span(it.range, look.soft); s.setSpan(StyleSpan(Typeface.ITALIC), it.range.first, it.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE) }
            return
        }
        Regex("[{}\\[\\],:]").findAll(t).forEach { span(it.range, Wash.alpha(look.ink, 0.6f)) }
        NUM.findAll(t).forEach { span(it.range, c(0xFFE0603A.toInt())) }
        STR.findAll(t).forEach { span(it.range, c(0xFF1E9F6F.toInt())) }
        KEY.findAll(t).forEach { span(it.groups[1]!!.range, c(0xFF7B5CE6.toInt())) }
        COMMENT.findAll(t).filter { m -> t.lastIndexOf('\n', m.range.first).let { st -> t.substring(st + 1, m.range.first).count { it == '"' } % 2 == 0 } }.forEach {
            span(it.range, look.soft); s.setSpan(StyleSpan(Typeface.ITALIC), it.range.first, it.range.last + 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun text(t: String, size: Float, colour: Int, medium: Boolean = false) = TextView(act).apply {
        text = t; textSize = size; setTextColor(colour)
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun chip(t: String, main: Boolean = false, run: () -> Unit) = text(t, 15f, if (main) 0xFFFFFFFF.toInt() else look.accent, true).apply {
        setPadding(px(16f), px(10f), px(16f), px(10f))
        background = if (main) GradientDrawable(GradientDrawable.Orientation.BL_TR, Wash.colours(act.setup)).apply { cornerRadius = act.dp(20f) }
            else GradientDrawable().apply { cornerRadius = act.dp(20f); setColor(Wash.alpha(look.accent, 0.12f)) }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8f) }
        setOnClickListener { run() }
    }
}

// A ScrollView that always keeps the drag. Selectable or editable text asks
// its parent not to steal touches once it has been touched, and after that
// the page stopped scrolling. Selection handles are their own windows, so
// they still work. Sideways rows (chips) inside still get their drag.
class Glide(context: android.content.Context) : ScrollView(context) {
    private var sideways = false
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) sideways = hits(this, e.rawX.toInt(), e.rawY.toInt())
        return super.dispatchTouchEvent(e)
    }
    override fun requestDisallowInterceptTouchEvent(disallow: Boolean) { if (sideways || !disallow) super.requestDisallowInterceptTouchEvent(disallow) }
    private fun hits(v: android.view.View, x: Int, y: Int): Boolean {
        if (v !== this && v is HorizontalScrollView && v.isShown) {
            val r = android.graphics.Rect(); v.getGlobalVisibleRect(r); if (r.contains(x, y)) return true
        }
        return v is android.view.ViewGroup && (0 until v.childCount).any { hits(v.getChildAt(it), x, y) }
    }
}
