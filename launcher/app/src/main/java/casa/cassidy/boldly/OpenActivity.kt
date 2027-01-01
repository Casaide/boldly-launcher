package casa.cassidy.boldly

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

// Open a file with Boldly (from the Claude app, a chat, Files, or "Open a
// file" in the hold menu): it says in plain words what would change, and
// only Apply changes anything. Home then offers Undo.
class OpenActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    // What came in: its name and first part, shown when Boldly can't use it.
    private var arrived: Pair<String, String> = "" to ""
    private var pieces: JSONObject? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (intent.getBooleanExtra("pick", false) && state == null) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 1)
            return
        }
        val uri = if (intent.action == Intent.ACTION_SEND) (if (android.os.Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)) ?: intent.clipData?.getItemAt(0)?.uri else intent.data
        val text = if (uri == null) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() else null
        load(uri, text)
    }

    @Deprecated("Activity result")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val uri = data?.data
        if (result != RESULT_OK || uri == null) return finish()
        load(uri, null)
    }

    private fun load(uri: Uri?, text: String?) = io.execute {
        val name = uri?.let { u -> runCatching { contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull() ?: u.lastPathSegment } ?: ""
        val bytes = text?.encodeToByteArray() ?: uri?.let { u -> runCatching { contentResolver.openInputStream(u)?.use { it.readBytes().take(4_000_000).toByteArray() } }.getOrNull() } ?: ByteArray(0)
        val read = Swap.take(name, bytes)
        arrived = name to bytes.take(4000).toByteArray().decodeToString()
        val folder = Folder(this)
        val store = AppStore(this).apply { peek() }
        val lines = ArrayList<String>()
        val files = LinkedHashMap<String, String>()
        // Which file each line is about, so lines the picture already shows can go.
        val about = HashMap<String, String>()
        read.files.forEach { (key, t) ->
            // A whole app's or a routine's file: said by what it is.
            if (key.startsWith("apps/") || key.startsWith("routines/") || key.startsWith("plugins/")) {
                val there = File(folder.dir, key).exists()
                val title = runCatching { if (key.endsWith(".cue")) (runCatching { Cue.loose(t) }.getOrNull()?.optString("title") ?: Syntax.parse(Engine.of(this).syntax, t).title) else JSONObject(t.lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")).optString("title") }.getOrNull().orEmpty()
                val what = when {
                    key.startsWith("routines/") -> "one of yours" + if (title.isNotEmpty()) ", “$title”" else ""
                    key.startsWith("plugins/") && key.endsWith("/plugin.cue") -> "the plugin " + title.ifEmpty { key.split('/')[1] } + " (off until you turn it on)"
                    key.startsWith("plugins/") -> "${key.substringAfterLast('/')} for the plugin ${key.split('/')[1]}"
                    key.endsWith("/app.json") || key.endsWith("/app.cue") -> "the app " + (title.ifEmpty { key.split('/')[1] })
                    else -> "${key.substringAfter('/').substringAfter('/')} in ${key.split('/')[1]}"
                }
                val ok = if (key.endsWith(".js")) true else if (key.endsWith(".cue")) runCatching { Cue.loose(t) }.isSuccess || runCatching { Syntax.parse(Engine.of(this).syntax, t) }.isSuccess else runCatching { JSONObject(t.lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")) }.isSuccess
                files[key] = if (ok) t else Swap.lenient(t)?.toString(2) ?: t
                lines += ((if (there) "Changes " else "Adds ") + what).also { about[it] = key }
                return@forEach
            }
            val file = "$key.cue"
            val after = runCatching { Cue.parse(t) }.getOrNull() ?: Swap.lenient(t)
            if (after == null) { lines += "$key doesn't read as JSON or CUE, so it was left out"; return@forEach }
            val before = runCatching { Cue.parse(folder.file(key).readText()) }.getOrDefault(JSONObject())
            val said = Swap.changes(key, before, after, store)
            // As it came, so its comments are kept (JSON is CUE too).
            if (said.isNotEmpty()) { files[file] = if (runCatching { Cue.parse(t) }.isSuccess) t else after.toString(2); lines += said; said.forEach { about[it] = file } }
        }
        pieces = read.pieces
        val home = runCatching { Cue.parse(folder.file("home").readText()) }.getOrDefault(JSONObject())
        runOnUiThread { review(folder, files, lines, read.skipped, ChangePreview(this, folder.read(night()), store).let { p -> p.build(files, home)?.let { v -> v to lines.filter { l -> about[l] !in p.shows && p.says.none { l.startsWith(it) } } } }) }
    }

    // A colour said as #RRGGBB gets a dot of that colour in front of it.
    private fun dots(t: String): CharSequence {
        val out = android.text.SpannableStringBuilder()
        var at = 0
        Regex("#[0-9A-Fa-f]{6}").findAll(t).forEach { m ->
            out.append(t, at, m.range.first)
            val c = android.graphics.Color.parseColor(m.value)
            out.append("● ", android.text.style.ForegroundColorSpan(c), 0)
            out.append(m.value)
            at = m.range.last + 1
        }
        return out.append(t.substring(at))
    }

    private fun night() = resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES

    // picture: the change drawn as it will look, and the lines still to say in words.
    private fun review(folder: Folder, files: Map<String, String>, lines: List<String>, skipped: List<String>, picture: Pair<android.view.View, List<String>>? = null) {
        val look = folder.read(night()).look
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Wash.panel(this@OpenActivity, look, Wash.STRANDS, dp(28f))
            elevation = dp(12f)
            val p = dp(22f).toInt()
            setPadding(p, p, p, dp(12f).toInt())
        }
        fun text(t: String, size: Float, colour: Int, bold: Boolean = false) = TextView(this).apply {
            this.text = t; textSize = size; setTextColor(colour)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setLineSpacing(0f, 1.15f)
        }
        box.addView(text(if (files.isNotEmpty()) "Try this?" else if (skipped.isNotEmpty()) "Boldly can't use this yet" else "Nothing to change", 22f, look.ink, true))
        if (files.isNotEmpty()) box.addView(text("Nothing runs until you tap it, and Undo puts it all back.", 14f, look.soft))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10f).toInt(), 0, dp(6f).toInt()) }
        picture?.let { (v, _) -> list.addView(v, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6f).toInt() }) }
        val words = picture?.second ?: lines.ifEmpty { if (files.isEmpty() && skipped.isEmpty()) listOf("This is already how your home is.") else emptyList() }
        words.forEach { list.addView(text("• $it", 15f, look.ink).apply { text = dots(text.toString()); setPadding(0, dp(3f).toInt(), 0, dp(3f).toInt()) }) }
        skipped.forEach { list.addView(text(it, 14f, look.soft).apply { setPadding(0, dp(6f).toInt(), 0, 0) }) }
        // Never a dead end: what arrived, and a way on.
        val (from, head) = arrived
        val stuck = files.isEmpty() && skipped.isNotEmpty() && head.isNotBlank()
        if (stuck) {
            list.addView(text("WHAT ARRIVED" + if (from.isNotEmpty()) " · $from" else "", 11f, look.accent, true).apply { letterSpacing = 0.14f; setPadding(0, dp(14f).toInt(), 0, dp(4f).toInt()) })
            val preview = text(head.lines().take(6).joinToString("\n"), 12f, look.ink).apply { typeface = Typeface.MONOSPACE }
            list.addView(preview)
            list.addView(text("Open the text", 14f, look.accent, true).apply { setPadding(0, dp(8f).toInt(), 0, 0); setOnClickListener { preview.text = head; visibility = android.view.View.GONE } })
            // Pieces of an app: add them to one of the apps here.
            pieces?.let { p ->
                val apps = runCatching { casa.cassidy.boldly.kit.AppView.list(this) }.getOrDefault(emptyList())
                if (apps.isNotEmpty()) list.addView(text("ADD TO AN APP", 11f, look.accent, true).apply { letterSpacing = 0.14f; setPadding(0, dp(16f).toInt(), 0, dp(2f).toInt()) })
                apps.forEach { a ->
                    val n = a.optString("name")
                    list.addView(text("${a.optString("title", n)}  →", 16f, look.ink, true).apply {
                        setPadding(0, dp(10f).toInt(), 0, dp(10f).toInt())
                        setOnClickListener {
                            val f = casa.cassidy.boldly.kit.AppView.part(File(folder.dir, "apps/$n"), "app") ?: return@setOnClickListener
                            val app = runCatching { casa.cassidy.boldly.kit.AppView.read(f) }.getOrNull() ?: return@setOnClickListener
                            val joined = Swap.join(app, JSONObject(p.toString()))
                            review(folder, mapOf("apps/$n/${f.name}" to if (f.name.endsWith(".cue")) casa.cassidy.boldly.kit.AppView.cue(joined) else joined.toString(2)), listOf("Adds ${p.keys().asSequence().joinToString(", ")} to ${a.optString("title", n)}"), emptyList())
                        }
                    })
                }
            }
        }
        box.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, -2, 1f))
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, dp(8f).toInt(), 0, 0) }
        fun button(t: String, filled: Boolean, run: () -> Unit) = TextView(this).apply {
            text = t; textSize = 16f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (filled) 0xFFFFFFFF.toInt() else look.accent)
            val p = dp(20f).toInt(); setPadding(p, dp(12f).toInt(), p, dp(12f).toInt())
            if (filled) background = GradientDrawable().apply { cornerRadius = dp(24f); setColor(look.accent) }
            setOnClickListener { run() }
        }
        buttons.addView(button(if (files.isEmpty()) "Close" else "Not now", false) { finish() })
        if (stuck) Agents(this).default()?.let { a ->
            buttons.addView(button("Ask ${a.name} to fix it", true) {
                val ask = "Boldly couldn't use this: ${skipped.joinToString("; ")}.\nPlease send it again as whole files, each in a fenced block with its path on the line before (like <!-- boldly:file apps/<name>/app.cue -->). Paths: routines/<name>.cue, apps/<name>/<file>.cue, widgets/<name>.json, home.json, dock.json, theme.json, menu.json.\n\nWhat I shared:\n" + arrived.second
                runCatching { startActivity(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ask).setPackage(a.app).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ask), "Ask to fix it")) } }
                finish()
            })
        }
        if (files.isNotEmpty()) buttons.addView(button("Try it", true) {
            io.execute {
                val fresh = files.keys.filter { !File(folder.dir, it).exists() }.toSet()
                val result = folder.applyAll(files, lines.firstOrNull())
                runOnUiThread {
                    val newApp = files.keys.firstOrNull { it in fresh && it.startsWith("apps/") && (it.endsWith("/app.json") || it.endsWith("/app.cue")) && result[it] == null }?.split('/')?.get(1)
                    startActivity(Intent(this, HomeActivity::class.java).putExtra("applied", result.values.count { it == null }).apply { if (newApp != null) putExtra("newapp", newApp) }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    finish()
                }
            }
        })
        box.addView(buttons)
        val root = FrameLayout(this).apply {
            setBackgroundColor(0x66101626)
            setOnClickListener { finish() }
            addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { val m = dp(12f).toInt(); setMargins(m, dp(80f).toInt(), m, m) })
            setOnApplyWindowInsetsListener { v, insets ->
                val b = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(0, b.top, 0, b.bottom)
                insets
            }
        }
        box.isClickable = true
        window.setDecorFitsSystemWindows(false)
        setContentView(root)
    }
}
