package casa.cassidy.boldly.term

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

/**
 * Changes one of Boldly's apps: its files, one at a time, in plain text.
 * Save goes through Boldly, which asks first and keeps the old copy, so
 * Undo puts it back. Examples can be changed too; Restore puts one back how it came.
 */
class EditActivity : Activity() {
    private lateinit var look: Look
    private lateinit var app: String
    private lateinit var text: EditText
    private lateinit var tabs: FrameLayout
    private var files: List<String> = emptyList()
    private var example = false
    private var at = 0
    private val loaded = mutableMapOf<String, String>()
    /** What each file says in Boldly now, to tell what changed. */
    private val base = mutableMapOf<String, String>()
    private var editing = false
    private var plugin: String? = null
    private var edited = false
    private lateinit var buttons: LinearLayout
    private lateinit var savedBar: View
    private lateinit var sheet: FrameLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        look = Look.of(this)
        window.setDecorFitsSystemWindows(false)
        val plugin = intent.getStringExtra("plugin").also { plugin = it }
        app = intent.getStringExtra("app") ?: plugin ?: return finish()

        val root = FrameLayout(this)
        root.addView(strands(look), FrameLayout.LayoutParams(-1, -1))
        root.addView(Veil(this, look, if (look.dark) floatArrayOf(.92f, .88f, .6f) else floatArrayOf(.86f, .78f, .5f)), FrameLayout.LayoutParams(-1, -1))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        col.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply {
                setImageResource(R.drawable.g_back); setColorFilter(look.ink); scaleType = ImageView.ScaleType.CENTER
                setOnClickListener { leave() }
            }, LinearLayout.LayoutParams(dpi(40f), dpi(44f)).apply { leftMargin = -dpi(8f) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(caps(look, if (plugin != null) "PLUGIN" else "EDIT", look.accent, 12f).apply { letterSpacing = .2f })
                addView(label(look, app, 24f, 300))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dpi(4f) })
        }, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = dpi(16f); rightMargin = dpi(16f); topMargin = dpi(8f) })
        tabs = FrameLayout(this)
        col.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(tabs) },
            LinearLayout.LayoutParams(-1, -2).apply { leftMargin = dpi(16f); rightMargin = dpi(16f); topMargin = dpi(10f) })
        text = EditText(this).apply {
            background = null; textSize = 13f; typeface = Look.mono(context); setTextColor(look.ink); gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            setHorizontallyScrolling(false); setPadding(dpi(16f), dpi(14f), dpi(16f), dpi(14f))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable) { paint(e); if (editing) drawButtons() }
            })
            // Reading first; a tap on the code starts editing.
            showSoftInputOnFocus = false; isCursorVisible = false
            setOnTouchListener { _, e -> if (e.actionMasked == android.view.MotionEvent.ACTION_UP && !editing) startEdit(); false }
        }
        col.addView(FrameLayout(this).apply {
            cardLook(look, 24f); clipToOutline = true
            addView(ScrollView(context).apply { addView(text, FrameLayout.LayoutParams(-1, -2)) }, FrameLayout.LayoutParams(-1, -1))
        }, LinearLayout.LayoutParams(-1, 0, 1f).apply { leftMargin = dpi(12f); rightMargin = dpi(12f); topMargin = dpi(12f) })
        savedBar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE
            setPadding(dpi(18f), 0, dpi(8f), 0); cardLook(look, 22f)
            addView(label(look, "Saved", 15f, 600), LinearLayout.LayoutParams(0, -2, 1f))
            addView(label(look, "Undo", 15f, 600, look.accent).apply { setPadding(dpi(14f), dpi(10f), dpi(14f), dpi(10f)); setOnClickListener { savedBar.visibility = View.GONE; undoSave() } })
        }
        col.addView(savedBar, LinearLayout.LayoutParams(-1, dpi(44f)).apply { leftMargin = dpi(12f); rightMargin = dpi(12f); topMargin = dpi(10f) })
        buttons = LinearLayout(this)
        col.addView(buttons, LinearLayout.LayoutParams(-1, dpi(48f)).apply { leftMargin = dpi(12f); rightMargin = dpi(12f); topMargin = dpi(12f); bottomMargin = dpi(14f) })

        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        sheet = askSheet()
        root.addView(sheet, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { _, i ->
            val bars = i.getInsets(WindowInsets.Type.systemBars()); val ime = i.getInsets(WindowInsets.Type.ime())
            col.setPadding(0, bars.top, 0, maxOf(bars.bottom, ime.bottom)); i
        }
        root.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        setContentView(root)

        if (plugin != null) { editScript(plugin); return }
        Thread {
            val r = Engine.ask(JSONObject().put("op", "apps"))
            val a = (0 until (r.optJSONArray("apps")?.length() ?: 0)).map { r.getJSONArray("apps").getJSONObject(it) }.firstOrNull { it.optString("name") == app }
            runOnUiThread {
                if (a == null) { Toast.makeText(this, if (r.optBoolean("missing")) "Boldly isn't installed" else "There's no app called $app", 1).show(); finish(); return@runOnUiThread }
                example = a.optBoolean("example")
                files = (0 until (a.optJSONArray("files")?.length() ?: 0)).map { a.getJSONArray("files").getString(it) }
                edited = a.optBoolean("edited")
                drawTabs(); pick(0); drawButtons()
            }
        }.start()
    }

    /** A plugin script is a plain file here: Save writes it, Check reads its manifest. */
    private fun editScript(name: String) {
        val f = Scripts.file(name) ?: return finish()
        files = listOf(name); drawTabs()
        base[name] = f.readText(); loaded[name] = base[name]!!; text.setText(base[name])
        drawButtons()
    }

    /** The same words as Boldly's code view: read first, tap to edit, then Save or Cancel. */
    private fun drawButtons() {
        buttons.removeAllViews()
        val lp = { last: Boolean -> LinearLayout.LayoutParams(0, -1, 1f).apply { if (!last) rightMargin = dpi(8f) } }
        if (editing) {
            buttons.addView(pill(look, "Cancel").apply { setOnClickListener { cancel() } }, lp(false))
            val on = changed()
            buttons.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER; background = round(look.accent, dp(24f)); alpha = if (on) 1f else .4f
                addView(label(look, "Save", 16f, 600, if (look.dark) look.paper else 0xFFFFFFFF.toInt()))
                isClickable = on; if (on) setOnClickListener { save() }
            }, lp(true))
            return
        }
        val name = plugin
        if (name != null) {
            buttons.addView(pill(look, "Check", look.accent).apply { setOnClickListener {
                Thread { val why = Scripts.check(name); runOnUiThread { Toast.makeText(this@EditActivity, why?.replaceFirstChar { it.uppercase() } ?: "It reads right. Next in the shell: boldly plugin try $name", 1).show() } }.start()
            } }, lp(true))
            return
        }
        buttons.addView(pill(look, if (example && edited) "Restore" else "Undo", look.muted).apply {
            setOnClickListener { if (example && edited) restore() else undo() }
        }, lp(false))
        buttons.addView(pill(look, "Try it", look.accent).apply { setOnClickListener { op("open", "Opened $app") } }, lp(true))
    }

    private fun startEdit() {
        editing = true; savedBar.visibility = View.GONE
        text.showSoftInputOnFocus = true; text.isCursorVisible = true
        text.requestFocus()
        getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(text, 0)
        drawButtons()
    }

    private fun stopEdit() {
        editing = false
        text.showSoftInputOnFocus = false; text.isCursorVisible = false
        getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(text.windowToken, 0)
        drawButtons()
    }

    private fun changed(): Boolean { keep(); return loaded.any { (f, t) -> base[f] != null && base[f] != t } }

    private fun cancel() {
        loaded.clear(); loaded.putAll(base)
        files.getOrNull(at)?.let { text.setText(base[it] ?: "") }
        stopEdit()
    }

    /** Leaving with changes asks first, as Boldly does. */
    private fun leave() { if (editing && changed()) sheet.visibility = View.VISIBLE else finish() }

    override fun onBackPressed() { if (sheet.visibility == View.VISIBLE) sheet.visibility = View.GONE else leave() }

    private fun askSheet() = FrameLayout(this).apply {
        visibility = View.GONE
        setBackgroundColor(if (look.dark) 0x99050814.toInt() else 0x441A2444)
        setOnClickListener { visibility = View.GONE }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; cardLook(look, 26f); elevation = dp(16f); isClickable = true
            setPadding(dpi(20f), dpi(20f), dpi(20f), dpi(16f))
            addView(label(look, "Save your changes?", 22f, 300))
            fun choice(t: String, filled: Boolean, act: () -> Unit) = addView(
                (if (filled) LinearLayout(context).apply {
                    gravity = Gravity.CENTER; background = round(look.accent, dp(24f))
                    addView(label(look, t, 16f, 600, if (look.dark) look.paper else 0xFFFFFFFF.toInt()))
                } else pill(look, t)).apply { setOnClickListener { sheet.visibility = View.GONE; act() } },
                LinearLayout.LayoutParams(-1, dpi(48f)).apply { topMargin = dpi(10f) })
            choice("Save", true) { save(then = { finish() }) }
            choice("Discard", false) { finish() }
            choice("Keep editing", false) {}
        }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dpi(12f), 0, dpi(12f), dpi(24f)) })
    }

    private fun showSaved() {
        savedBar.visibility = View.VISIBLE
        savedBar.removeCallbacks(hideSaved); savedBar.postDelayed(hideSaved, 5000)
    }
    private val hideSaved = Runnable { savedBar.visibility = View.GONE }

    // Code colours shared with Boldly's code view; lighter in dark mode.
    private val cKey get() = if (look.dark) 0xFF9A82F0.toInt() else 0xFF7B5CE6.toInt()
    private val cStr get() = if (look.dark) 0xFF4FC18F.toInt() else 0xFF1E9F6F.toInt()
    private val cNum get() = if (look.dark) 0xFFF08A68.toInt() else 0xFFE0603A.toInt()
    // JSON and CUE: comments, strings (a key when ':' follows), bare field names, numbers and words.
    private val token = Regex("""//[^\n]*|"(?:[^"\\\n]|\\.)*"(?=\s*:)|"(?:[^"\\\n]|\\.)*"|[A-Za-z_#$][\w$]*(?=[ ?!]*:)|\b(?:true|false|null)\b|-?\b\d+(?:\.\d+)?\b""")

    private fun paint(e: android.text.Editable) {
        e.getSpans(0, e.length, android.text.style.ForegroundColorSpan::class.java).forEach { e.removeSpan(it) }
        e.getSpans(0, e.length, android.text.style.StyleSpan::class.java).forEach { e.removeSpan(it) }
        if (e.length > 60_000) return
        for (m in token.findAll(e)) {
            val t = m.value
            val after = e.subSequence(m.range.last + 1, minOf(e.length, m.range.last + 6)).toString().trimStart(' ', '?', '!')
            val colour = when {
                t.startsWith("//") -> look.muted
                after.startsWith(":") && (t.startsWith("\"") || t[0].isLetter() || t[0] == '_' || t[0] == '#' || t[0] == '$') -> cKey
                t.startsWith("\"") -> cStr
                else -> cNum
            }
            e.setSpan(android.text.style.ForegroundColorSpan(colour), m.range.first, m.range.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (t.startsWith("//")) e.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.ITALIC), m.range.first, m.range.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun drawTabs() {
        tabs.removeAllViews()
        tabs.addView(track(look, files, at) { keep(); pick(it) })
    }

    private fun keep() { files.getOrNull(at)?.let { loaded[it] = text.text.toString() } }

    private fun pick(i: Int) {
        at = i; drawTabs()
        val f = files.getOrNull(i) ?: return
        loaded[f]?.let { text.setText(it); return }
        text.setText("")
        Thread {
            val r = Engine.ask(JSONObject().put("op", "read").put("app", app).put("path", f))
            runOnUiThread { base[f] = r.optString("text"); if (at == i) { loaded[f] = r.optString("text"); text.setText(r.optString("text")) } }
        }.start()
    }

    /** Saves every changed file; Boldly asks first and keeps the old copy for Undo. */
    private var undoFiles: Map<String, String> = emptyMap()

    private fun save(then: () -> Unit = {}) {
        keep()
        val todo = loaded.filter { (f, t) -> base[f] != null && base[f] != t }
        if (todo.isEmpty()) { stopEdit(); then(); return }
        val name = plugin
        Thread {
            var why: String? = null
            for ((f, t) in todo) {
                if (name != null) { Scripts.file(name)?.writeText(t); continue }
                val r = Engine.ask(JSONObject().put("op", "write").put("app", app).put("path", f).put("text", t).put("cause", "terminal"), 180_000)
                if (!r.optBoolean("ok")) { why = say(r, "Not saved"); break }
            }
            runOnUiThread {
                if (why != null) { Toast.makeText(this, why, 1).show(); return@runOnUiThread }
                undoFiles = todo.mapValues { base[it.key]!! }
                base.putAll(todo); edited = true
                stopEdit(); showSaved(); then()
            }
        }.start()
    }

    /** Undo on the Saved bar: a plugin gets its old text back; an app goes through Boldly's undo. */
    private fun undoSave() {
        val name = plugin
        if (name == null) { undo(); return }
        undoFiles[name]?.let { old -> Scripts.file(name)?.writeText(old); base[name] = old; loaded[name] = old; text.setText(old) }
    }

    private fun undo() {
        Thread {
            val r = Engine.ask(JSONObject().put("op", "undo").put("app", app).put("cause", "terminal"), 180_000)
            runOnUiThread {
                Toast.makeText(this, if (r.optBoolean("ok")) "Put back the last version" else say(r, "Nothing to undo"), 1).show()
                if (r.optBoolean("ok")) { loaded.clear(); base.clear(); pick(at) }
            }
        }.start()
    }

    private fun restore() {
        Thread {
            val r = Engine.ask(JSONObject().put("op", "restore").put("app", app).put("cause", "terminal"), 180_000)
            runOnUiThread {
                Toast.makeText(this, if (r.optBoolean("ok")) "$app is back to how it came" else say(r, "Couldn't restore it"), 1).show()
                if (r.optBoolean("ok")) { loaded.clear(); base.clear(); edited = false; pick(at); drawButtons() }
            }
        }.start()
    }

    private fun copy() {
        val to = "my-$app"
        Thread {
            val r = Engine.ask(JSONObject().put("op", "copy").put("app", app).put("to", to).put("cause", "terminal"), 180_000)
            runOnUiThread {
                if (r.optBoolean("ok")) { startActivity(intent.putExtra("app", r.optString("name", to))); finish() }
                else Toast.makeText(this, say(r, "Couldn't copy it"), 1).show()
            }
        }.start()
    }

    private fun op(name: String, done: String) {
        Thread {
            val r = Engine.ask(JSONObject().put("op", name).put("app", app))
            runOnUiThread { Toast.makeText(this, if (r.optBoolean("ok")) done else say(r, "That didn't work"), 1).show() }
        }.start()
    }

    private fun say(r: JSONObject, fallback: String) = when {
        r.optBoolean("missing") -> "Boldly isn't installed"
        r.optBoolean("old") -> "Update Boldly for this"
        r.optString("error").contains("doesn't know") -> "This Boldly can't do that yet. It comes with the next Boldly build"
        else -> r.optString("error").ifEmpty { fallback }
    }
}
