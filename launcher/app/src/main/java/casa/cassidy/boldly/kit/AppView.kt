package casa.cassidy.boldly.kit

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import casa.cassidy.boldly.Engine
import casa.cassidy.boldly.Folder
import casa.cassidy.boldly.IconStore
import casa.cassidy.boldly.WidgetRender
import casa.cassidy.boldly.Look
import casa.cassidy.boldly.Wash
import casa.cassidy.boldly.dp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// A full-screen view made of files: <Boldly folder>/apps/<name>/app.cue (or app.json).
// Drawn by the widget renderer (Text, Row, Column, Button...) with live ones
// (Dial, Chart, Bars, Radar, Meter, Spark), screens with tabs, live sources
// that call Boldly's verbs (watch/take/stop streams, or a read every so
// often), "values" made from them by Lens, and buzz/click effects. Only the
// sources the open screen uses run, and all of them stop the moment the view
// leaves the screen. The scanner (apps/scanner) is the first one.
object AppView {
    // Each app is its own task (own card in recent apps), found again by its
    // name in the intent's data: opening B never brings back A.
    fun open(context: Context, name: String) = context.startActivity(
        Intent(context, AppActivity::class.java).setData(android.net.Uri.parse("boldly-app:$name")).putExtra("view", name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT))

    private fun root(context: Context) = File(context.getExternalFilesDir(null) ?: context.filesDir, "boldly/apps")

    // Apps that come with Boldly as examples (assets/boldly/apps/<name>/).
    fun examples(context: Context): List<String> = context.assets.list("boldly/apps").orEmpty().toList()

    // apps/<name>/ in the Boldly folder. An example is put there the first
    // time; after that a newer Boldly updates only the files nobody changed
    // (each shipped file's fingerprint is kept), never an edited copy, and
    // doesn't bring back files someone deleted (restore() does that).
    fun dir(context: Context, name: String): File {
        val d = File(root(context), name)
        if (name in examples(context)) runCatching { seed(context, name, d, force = false) }
        return d
    }

    // Examples someone deleted: not put back by an update, until Undo.
    fun removed(context: Context): Set<String> = context.getSharedPreferences("boldly-apps-removed", Context.MODE_PRIVATE).all.keys
    fun setRemoved(context: Context, name: String, gone: Boolean) = context.getSharedPreferences("boldly-apps-removed", Context.MODE_PRIVATE).edit()
        .apply { if (gone) putBoolean(name, true) else remove(name) }.apply()

    // Puts an example's shipped files back, over whatever is there.
    fun restore(context: Context, name: String) { if (name in examples(context)) seed(context, name, File(root(context), name), force = true) }

    private fun seed(context: Context, name: String, d: File, force: Boolean) {
        val prefs = context.getSharedPreferences("boldly-apps", Context.MODE_PRIVATE)
        val edit = prefs.edit()
        val shippedNow = HashSet<String>()
        fun walk(asset: String, rel: String) {
            val kids = context.assets.list(asset).orEmpty()
            if (kids.isEmpty()) {
                val bytes = context.assets.open(asset).use { it.readBytes() }
                val f = File(d, rel); val key = "$name/$rel"; val shipped = sum(bytes)
                val was = prefs.getString(key, null)
                // An example now shipped as .cue: a .json of the same name someone
                // changed keeps being read, so the .cue isn't put beside it.
                val json = File(d, rel.removeSuffix(".cue") + ".json")
                val theirs = rel.endsWith(".cue") && json.exists() && prefs.getString("$name/${rel.removeSuffix(".cue")}.json", null) != sum(json.readBytes())
                if (theirs && !force) return
                val write = force || (was == null && !f.exists()) || (f.exists() && was != null && was != shipped && sum(f.readBytes()) == was)
                if (write) { f.parentFile?.mkdirs(); f.writeBytes(bytes) }
                if (write || was == null) edit.putString(key, shipped)
                shippedNow.add(key)
            } else kids.forEach { walk("$asset/$it", if (rel.isEmpty()) it else "$rel/$it") }
        }
        walk("boldly/apps/$name", "")
        // Files Boldly no longer ships (app.json once app.cue came): gone if
        // nobody changed them, kept if someone did.
        prefs.all.forEach { (k, v) ->
            if (!k.startsWith("$name/") || k in shippedNow) return@forEach
            val f = File(d, k.removePrefix("$name/"))
            if (!f.exists() || sum(f.readBytes()) == v) { f.delete(); edit.remove(k) }
        }
        edit.apply()
    }

    private fun sum(b: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }.take(16)

    // Whether someone changed an example's files from what came with Boldly.
    fun edited(context: Context, name: String): Boolean {
        val prefs = context.getSharedPreferences("boldly-apps", Context.MODE_PRIVATE)
        return prefs.all.any { (k, v) -> k.startsWith("$name/") && File(File(root(context), name), k.removePrefix("$name/")).let { it.exists() && sum(it.readBytes()) != v } }
    }

    // JSON with // comments on their own lines, as the Boldly folder's files allow.
    fun json(f: File): JSONObject = JSONObject(f.readText().lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n"))

    // One app from its files: app.cue (or app.json), plus live, values and
    // screens/<name> when the app is split up (the scanner is). Each file may
    // be CUE (.cue) or JSON with // comments (.json); where both are there,
    // the .cue one is read.
    fun load(context: Context, name: String): JSONObject {
        val d = dir(context, name)
        val spec = read(part(d, "app") ?: throw IllegalArgumentException("no app.cue or app.json"))
        part(d, "live")?.let { spec.put("live", read(it)) }
        part(d, "values")?.let { spec.put("values", read(it)) }
        File(d, "screens").listFiles { f -> f.name.endsWith(".json") || f.name.endsWith(".cue") }
            ?.groupBy { it.nameWithoutExtension }?.toSortedMap()?.forEach { (n, fs) ->
                val f = fs.firstOrNull { it.name.endsWith(".cue") } ?: fs.first()
                val screens = spec.optJSONObject("screens") ?: JSONObject().also { spec.put("screens", it) }
                runCatching { screens.put(n, read(f)) }.onFailure { throw IllegalArgumentException("screens/${f.name}: ${it.message}") }
            }
        return spec
    }

    // stem.cue, else stem.json, else null.
    fun part(d: File, stem: String): File? = File(d, "$stem.cue").takeIf { it.exists() } ?: File(d, "$stem.json").takeIf { it.exists() }

    fun read(f: File): JSONObject = if (f.name.endsWith(".cue")) casa.cassidy.boldly.Cue.parse(f.readText()) else json(f)

    // Gives an app file a new title, keeping everything else as written
    // (comments too, in a .cue file).
    fun retitle(f: File, title: (String) -> String) {
        val old = read(f).optString("title", f.parentFile?.name.orEmpty())
        if (!f.name.endsWith(".cue")) { f.writeText(read(f).put("title", title(old)).toString(2)); return }
        val line = Regex("(?m)^title:\\s*\".*\"\\s*$")
        val t = "title: " + JSONObject.quote(title(old))
        val text = f.readText()
        f.writeText(if (line.containsMatchIn(text)) line.replaceFirst(text, Regex.escapeReplacement(t)) else "$t\n$text")
    }

    // A value as CUE the way the example apps are written: top-level fields
    // without braces, short structs on one line, bare keys where CUE allows.
    fun cue(o: JSONObject): String = buildString { fields(o, "", this) }

    private val WORD = Regex("^[A-Za-z][A-Za-z0-9_]*$")
    private val KEYWORDS = setOf("if", "for", "in", "let", "package", "import", "true", "false", "null", "func")
    private fun key(k: String) = if (WORD.matches(k) && k !in KEYWORDS) k else JSONObject.quote(k)
    private fun inline(v: Any?): String = when (v) {
        is JSONObject -> v.keys().asSequence().joinToString(", ", "{", "}") { key(it) + ": " + inline(v.opt(it)) }
        is JSONArray -> (0 until v.length()).joinToString(", ", "[", "]") { inline(v.opt(it)) }
        is String -> JSONObject.quote(v).replace("\\/", "/")
        null, JSONObject.NULL -> "null"
        else -> v.toString()
    }
    private fun value(v: Any?, ind: String, room: Int): String {
        val one = inline(v)
        val empty = (v as? JSONObject)?.length() == 0 || (v as? JSONArray)?.length() == 0
        if (one.length + ind.length <= room || (v !is JSONObject && v !is JSONArray) || empty) return one
        val inner = "$ind\t"
        return if (v is JSONArray) (0 until v.length()).joinToString("", "[\n", "$ind]") { inner + value(v.opt(it), inner, 120) + ",\n" }
        else buildString { append("{\n"); fields(v as JSONObject, inner, this); append(ind).append("}") }
    }
    private fun fields(o: JSONObject, ind: String, out: StringBuilder) = o.keys().forEach { k ->
        out.append(ind).append(key(k)).append(": ").append(value(o.opt(k), ind, if (ind.isEmpty()) 60 else 120)).append('\n')
    }

    // Every app there is, for home, the Capabilities sheet and Terminal.
    fun list(context: Context): List<JSONObject> {
        val ex = examples(context)
        val gone = removed(context)
        val packs = casa.cassidy.boldly.Packs(context)
        val names = (ex.filterNot { it in gone || packs.appOff(it) } + root(context).list().orEmpty().filterNot { it.startsWith(".") }).distinct().sorted()
        return names.mapNotNull { n ->
            val d = dir(context, n)
            val app = part(d, "app") ?: return@mapNotNull null
            runCatching { read(app) }.getOrNull()?.let {
                JSONObject().put("name", n).put("title", it.optString("title", n)).put("glyph", it.optString("glyph", "routine"))
                    .put("example", n in ex).put("edited", n in ex && edited(context, n))
                    .put("files", JSONArray(d.walkTopDown().filter { f -> f.isFile }.map { f -> f.relativeTo(d).path }.sorted().toList()))
            }
        }
    }
}

class AppActivity : Activity() {
    companion object {
        private val shown = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()
        // Forgets what an app's screens showed (after unlinking an account, say).
        fun forget(context: android.content.Context, app: String) { shown.remove(app); File(context.cacheDir, "boldly-answers/$app.json").delete() }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var spec: JSONObject
    private lateinit var look: Look
    private lateinit var strands: IntArray
    private lateinit var stage: FrameLayout
    private var calm = false
    private val verbs by lazy { Engine.of(this).verbs.associateBy { it.name } }

    // The screen showing, its tab, and the way back.
    private var screen = ""; private var tab = 0
    private val trail = ArrayList<Pair<String, Int>>()
    private val state = JSONObject()
    private val raw = JSONObject()
    private var values = JSONObject()
    private val lens = Lens()

    // Parts bound to data, updated in place each tick.
    private val binds = ArrayList<() -> Unit>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setDecorFitsSystemWindows(false)
        val name = intent.getStringExtra("view") ?: intent.data?.schemeSpecificPart ?: run { finish(); return }
        spec = runCatching { AppView.load(this, name) }.getOrElse {
            android.widget.Toast.makeText(this, "Boldly can't read apps/$name: ${it.message}", android.widget.Toast.LENGTH_LONG).show()
            finish(); return
        }
        runCatching {
            val label = spec.optString("title", name)
            setTaskDescription(if (android.os.Build.VERSION.SDK_INT >= 33) android.app.ActivityManager.TaskDescription.Builder().setLabel(label).build()
                else @Suppress("DEPRECATION") android.app.ActivityManager.TaskDescription(label))
        }
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val setup = Folder(this).read(night)
        look = setup.look
        strands = Wash.colours(setup)
        calm = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        spec.optJSONObject("state")?.let { s -> s.keys().forEach { state.put(it, s.get(it)) } }
        stage = FrameLayout(this)
        stage.post {
            val art = runCatching { assets.open("${setup.background}.jpg").use(BitmapFactory::decodeStream) }.getOrNull()
            stage.background = BitmapDrawable(resources, Wash.sheet(this, stage.width.coerceAtLeast(1), stage.height.coerceAtLeast(1), look, strands, art))
        }
        setContentView(stage)
        window.statusBarColor = 0; window.navigationBarColor = 0
        // Named before the first screen opens: what it showed last time is kept under this name.
        appName = name
        val first = spec.optString("start", spec.optJSONObject("screens")?.keys()?.next() ?: "")
        // Back where it was left: the same screen, tab, way back and switches.
        val kept = getSharedPreferences("boldly-app-where", MODE_PRIVATE).getString(name, null)?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (kept != null && spec.optJSONObject("screens")?.has(kept.optString("screen")) == true) {
            kept.optJSONObject("state")?.let { st -> st.keys().forEach { state.put(it, st.get(it)) } }
            kept.optJSONArray("trail")?.let { t -> for (i in 0 until t.length()) t.optJSONArray(i)?.let { trail.add(it.optString(0) to it.optInt(1)) } }
            go(kept.optString("screen"), kept.optInt("tab"), push = false)
        } else go(first, 0, push = false)
        ahead()
        // Switches left on last time ask again (once) for their rules' actions.
        // Toggles left on whose turning-on runs something (Keep screen on) run it again.
        fun walk(o: Any?) {
            when (o) {
                is JSONObject -> {
                    if (o.optString("name") == "toggle") o.optJSONObject("context")?.let { c ->
                        val k = c.optString("key"); val r = c.optJSONObject("on")
                        if (r != null && state.optBoolean(k)) main.postDelayed({ Thread { Engine.of(this).run(r.optString("name"), r.optJSONObject("with") ?: JSONObject(), "view").let { res -> if (!res.ok) main.post { state.put(k, false); update() } } }.start() }, 800)
                    }
                    o.keys().forEach { walk(o.opt(it)) }
                }
                is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i))
            }
        }
        walk(spec.optJSONObject("screens"))
        (allRulesEverywhere().map { it.optString("if").removePrefix("/state/") } + routines().map { it.value.optString("while") })
            .filter { k -> k.isNotEmpty() && state.optBoolean(k) }.distinct().forEach(::switched)
    }

    // ---- Screens ----------------------------------------------------------------

    private fun screenSpec() = spec.optJSONObject("screens")?.optJSONObject(screen) ?: JSONObject()

    private fun go(to: String, t: Int, push: Boolean = true) {
        if (push && screen.isNotEmpty()) trail.add(screen to tab)
        stopLive()
        screen = to; tab = t
        draw()
        startLive()
        syncBack()
    }

    private var appName = ""

    // Back goes up one screen (an instrument to the picker), then out of the
    // app. Android 13+ gets it from the back gesture with the predictive
    // animation: the callback is on only while there is a screen to go back
    // to, so on the first screen the system's own back-to-home preview shows.
    private val backOne by lazy { android.window.OnBackInvokedCallback { back() } }
    private var backOn = false

    private fun syncBack() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val want = trail.isNotEmpty()
        if (want == backOn) return
        backOn = want
        if (want) onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, backOne)
        else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backOne)
    }

    private fun keep() {
        if (appName.isEmpty()) return
        val t = JSONArray(); trail.forEach { t.put(JSONArray().put(it.first).put(it.second)) }
        getSharedPreferences("boldly-app-where", MODE_PRIVATE).edit()
            .putString(appName, JSONObject().put("screen", screen).put("tab", tab).put("trail", t).put("state", state).toString()).apply()
    }

    private fun back() {
        if (trail.isEmpty()) { finish(); return }
        val (s, t) = trail.removeAt(trail.size - 1)
        go(s, t, push = false)
    }

    @Deprecated("Back") override fun onBackPressed() {
        if (trail.isEmpty()) { super.onBackPressed(); return }
        val (s, t) = trail.removeAt(trail.size - 1)
        go(s, t, push = false)
    }

    private fun draw() {
        binds.clear()
        stage.removeAllViews()
        val s = screenSpec()
        val tabs = s.optJSONArray("tabs")
        val view = tabs?.optJSONObject(tab.coerceIn(0, (tabs.length() - 1).coerceAtLeast(0)))?.optJSONObject("view") ?: s.optJSONObject("view") ?: JSONObject()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val pad = dp(20f).toInt()
        stage.setOnApplyWindowInsetsListener { v, ins ->
            val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars())
            col.setPadding(pad, bars.top + dp(8f).toInt(), pad, bars.bottom + dp(16f).toInt()); ins
        }
        // Heading: back, title, and the screen's tabs.
        col.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "‹"; textSize = 30f; setTextColor(look.ink); setPadding(0, 0, dp(14f).toInt(), dp(4f).toInt())
                contentDescription = "Back"; setOnClickListener { back() }
            })
            addView(TextView(context).apply {
                text = s.optString("title", spec.optString("title")); textSize = 26f; setTextColor(look.ink)
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            // </>: this app's files, in Boldly's code view (Edit, Try it, Undo).
            addView(android.widget.ImageView(context).apply {
                setImageResource(casa.cassidy.boldly.R.drawable.g_code); imageTintList = android.content.res.ColorStateList.valueOf(look.soft)
                val q = dp(10f).toInt(); setPadding(q, q, q, q); contentDescription = "See how it works"
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Wash.alpha(look.ink, 0.06f)) }
                setOnClickListener {
                    startActivity(Intent(this@AppActivity, casa.cassidy.boldly.HomeActivity::class.java).putExtra("code", "apps/$appName")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                }
            }, LinearLayout.LayoutParams(dp(44f).toInt(), dp(44f).toInt()))
        })
        if (tabs != null && tabs.length() > 1) col.addView(tabRow(tabs), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f).toInt(); bottomMargin = dp(6f).toInt() })
        val body = render.build(view) { root() }
        col.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(12f).toInt() })
        stage.addView(col, FrameLayout.LayoutParams(-1, -1))
        stage.requestApplyInsets()
        update()
    }

    private fun tabRow(tabs: JSONArray) = LinearLayout(this).apply {
        background = GradientDrawable().apply { cornerRadius = dp(22f); setColor(Wash.alpha(look.ink, 0.06f)) }
        val p = dp(4f).toInt(); setPadding(p, p, p, p)
        for (i in 0 until tabs.length()) addView(TextView(context).apply {
            text = tabs.optJSONObject(i)?.optString("label"); textSize = 14f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (i == tab) look.ink else look.soft); minHeight = dp(40f).toInt()
            if (i == tab) background = GradientDrawable().apply { cornerRadius = dp(18f); setColor(look.card) }
            setOnClickListener { if (i != tab) { haptic(8); go(screen, i, push = false) } }
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }

    // ---- Parts ------------------------------------------------------------------
    // Drawn by the widget renderer, updated in place, with the live parts added.

    private fun root(): JSONObject = JSONObject().put("v", values).put("state", state).put("live", raw)

    private fun at(v: Any?): Any? = when (v) {
        is JSONObject -> if (v.has("path")) Lens.path(root(), v.getString("path")) else v
        is String -> if (v.startsWith("/")) Lens.path(root(), v) else v
        else -> v
    }

    private fun truthy(v: Any?) = when (v) {
        null, JSONObject.NULL -> false; is Boolean -> v; is Number -> v.toDouble() != 0.0
        is String -> v.isNotEmpty() && v != "false"; is JSONArray -> v.length() > 0; else -> true
    }

    private val render by lazy {
        val icons = IconStore(this, dp(40f).toInt()).apply { begin(look.dark) }
        WidgetRender(this, icons, Engine.of(this).store, look) { e -> act(e) }.also { r ->
            r.strands = strands
            r.bind = { f -> binds.add(f); runCatching(f) }
            r.missing = "–"
            r.parts["Card"] = { p, m -> card(p, m) }
            r.parts["Grid"] = { p, m -> grid(p, m) }
            r.parts["Tile"] = { p, m -> tile(p, m) }
            r.parts["Dial"] = { p, m -> live(Dial(this, look, strands), p, m) }
            r.parts["Chart"] = { p, m -> live(Chart(this, look, strands), p, m) }
            r.parts["Bars"] = { p, m -> live(Bars(this, look, strands), p, m) }
            r.parts["Radar"] = { p, m -> live(Radar(this, look, strands), p, m) }
            r.parts["Meter"] = { p, m -> live(Meter(this, look, strands), p, m) }
            r.parts["Spark"] = { p, m -> live(Spark(this, look, strands), p, m) }
            r.parts["Shelf"] = { p, m -> Shelf.shelf(this, p, m) }
            r.parts["Poster"] = { p, m -> Shelf.poster(this, look, strands, p, m, inGrid = p.optBoolean("fill")) }
            // Any capability's answer, drawn: {"component": "Result", "run": "wifi.scan", "with": {}}
            r.parts["Result"] = { p, _ -> ResultView(this, look, strands).also { v -> v.post { v.run(p.optString("run"), p.optJSONObject("with") ?: JSONObject(), "view") } } }
        }
    }

    private fun live(view: LivePart, p: JSONObject, m: WidgetRender.Made): View {
        view.calm = calm
        // A dragged level on a dial sets its state key, kept with the app.
        if (view is Dial) view.onLevel = { k, v -> state.put(k, if (v % 1 == 0f) v.toInt() else v.toDouble()); update(); keep() }
        m.on { view.set(p) { m.value(it) } }
        return view
    }

    private fun shade(warm: Boolean) = if (warm) GradientDrawable(GradientDrawable.Orientation.TL_BR, strands).apply { cornerRadius = dp(22f) }
        else GradientDrawable().apply { cornerRadius = dp(22f); setColor(look.glass); if (look.dark) setStroke(dp(1f).toInt(), Wash.alpha(look.ink, 0.10f)) }

    // A soft card around a column of parts; "warm" fills it with the strands colours.
    private fun card(p: JSONObject, m: WidgetRender.Made): View {
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; val c = dp(16f).toInt(); setPadding(c, c, c, c); background = shade(p.optBoolean("warm")) }
        val c = p.optJSONArray("children") ?: JSONArray()
        val gap = dp(p.optInt("gap", 6).toFloat()).toInt()
        for (i in 0 until c.length()) m.child(c.optString(i))?.let { l.addView(it, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = gap }) }
        m.click(p.optJSONObject("action"))?.let { f -> l.setOnClickListener { f() } }
        // On the strands colours, words are white so they read on any part of it.
        if (p.optBoolean("warm")) whiten(l)
        return l
    }

    private fun whiten(v: View) {
        // A button on the strands colours: a white pill with the deep strand colour, so it reads.
        if (v is TextView && v.isClickable && v.background is GradientDrawable) {
            v.setTextColor(strands.first()); (v.background as GradientDrawable).setColor(0xF2FFFFFF.toInt()); return
        }
        if (v is TextView) { v.setTextColor(if (v.textSize < dp(15f)) 0xF2FFFFFF.toInt() else 0xFFFFFFFF.toInt()); v.setShadowLayer(dp(6f), 0f, dp(1f), 0x33000000) }
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) whiten(v.getChildAt(i))
    }

    private fun grid(p: JSONObject, m: WidgetRender.Made): View {
        val cols = p.optInt("columns", 2)
        val g = GridLayout(this).apply { columnCount = cols }
        val c = p.optJSONArray("children") ?: JSONArray()
        val gap = dp(10f).toInt()
        for (i in 0 until c.length()) m.child(c.optString(i))?.let { v ->
            g.addView(v, GridLayout.LayoutParams(GridLayout.spec(i / cols), GridLayout.spec(i % cols, 1f)).apply {
                width = 0; setMargins(if (i % cols == 0) 0 else gap / 2, if (i < cols) 0 else gap, if (i % cols == cols - 1) 0 else gap / 2, 0)
            })
        }
        return g
    }

    // An instrument on the picker: own-colour ring with its mark, title, reading, spark.
    private fun tile(p: JSONObject, m: WidgetRender.Made): View {
        // Words may come from a list item ("{name}"), so a Shelf can make one tile per item.
        fun said(k: String, or: String = "") = (m.value(p.opt(k)) ?: or).toString()
        val hue = runCatching { android.graphics.Color.parseColor(said("hue")) }.getOrDefault(look.accent)
        val l = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val c = dp(14f).toInt(); setPadding(c, c, c, c); background = shade(false)
            minimumHeight = dp(128f).toInt()
        }
        l.addView(TextView(this).apply {
            text = said("mark", said("title").take(1)); textSize = 15f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setTextColor(hue)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Wash.alpha(hue, 0.12f)); setStroke(dp(2f).toInt(), hue) }
        }, LinearLayout.LayoutParams(dp(36f).toInt(), dp(36f).toInt()))
        l.addView(TextView(this).apply {
            text = said("title"); textSize = 16f; setTextColor(look.ink); setPadding(0, dp(8f).toInt(), 0, 0)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        l.addView(TextView(this).apply {
            textSize = 13f; setTextColor(look.soft); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            m.on { text = m.value(p.opt("reading"))?.toString() ?: "" }
        })
        if (p.has("spark")) l.addView(live(Spark(this, look, strands), JSONObject().put("value", p.get("spark")), m), LinearLayout.LayoutParams(-1, dp(28f).toInt()).apply { topMargin = dp(6f).toInt() })
        m.click(p.optJSONObject("action"))?.let { f -> l.setOnClickListener { f() } }
        return l
    }

    // ---- Actions ------------------------------------------------------------------

    private fun act(e: JSONObject) {
        val ctx = e.optJSONObject("context") ?: JSONObject()
        haptic(10)
        when (e.optString("name")) {
            "go" -> go(ctx.optString("screen"), ctx.optInt("tab", 0))
            "back" -> back()
            "tab" -> go(screen, ctx.optInt("tab"), push = false)
            "toggle" -> {
                val k = ctx.optString("key"); val now = !state.optBoolean(k)
                state.put(k, now); update(); switched(k)
                // {"key": "awake", "on": {"name": "screen.awake", "with": {"on": true}}, "off": {...}}
                ctx.optJSONObject(if (now) "on" else "off")?.let { r -> Thread {
                    val res = Engine.of(this).run(r.optString("name"), r.optJSONObject("with") ?: JSONObject(), "view")
                    if (!res.ok) main.post { state.put(k, !now); update(); android.widget.Toast.makeText(this, res.error ?: "Not done", android.widget.Toast.LENGTH_SHORT).show() }
                }.start() }
            }
            "set" -> {
                val to = ctx.opt("to")
                state.put(ctx.optString("key"), to ?: JSONObject.NULL); update()
                ctx.optString("then").takeIf { it.isNotEmpty() }?.let { go(it, ctx.optInt("tab", 0)) }
            }
            "run" -> Thread {
                val r = Engine.of(this).run(ctx.optString("name"), ctx.optJSONObject("with") ?: JSONObject(), "view")
                if (!r.ok) main.post { android.widget.Toast.makeText(this, r.error ?: "Not done", android.widget.Toast.LENGTH_SHORT).show() }
            }.start()
        }
    }

    // ---- Live sources -----------------------------------------------------------

    private var worker: HandlerThread? = null
    private var bg: Handler? = null
    private val running = HashSet<String>()
    private val away = JSONObject()
    @Volatile private var stopping: Thread? = null

    private fun startLive() {
        val uses = screenSpec().optJSONArray("uses") ?: return
        val live = spec.optJSONObject("live") ?: return
        val t = HandlerThread("boldly-view").apply { start() }
        worker = t
        val h = Handler(t.looper); bg = h
        val srcs = (0 until uses.length()).mapNotNull { i -> uses.optString(i).let { n -> live.optJSONObject(n)?.let { n to it } } }
        srcs.forEach { running.add(it.first) }
        // Coming back starts clean: a trouble from before (not linked yet, say) is asked again.
        srcs.forEach { away.remove(it.first) }; state.put("away", away)
        // One question for everything this screen reads, not one card each.
        h.post {
            // The first time: one question for everything the app uses, on
            // every screen and in its player, so nothing asks at the last second.
            if (!askedAll) {
                askedAll = true
                val all = everything().filter { Engine.of(this).verb(it) != null }
                if (all.isNotEmpty() && Engine.of(this).permit(all, spec.optString("title", "This app"), "view")) granted.addAll(all)
            }
            val reads = srcs.map { (_, s) -> s.optString("watch").takeIf { it.isNotEmpty() }?.let { "$it.watch" } ?: s.optString("read") }
                .filter { n -> Engine.of(this).verb(n)?.reads == true }
            if (reads.size > 1 && !Engine.of(this).permit(reads, spec.optString("title", "This app"), "view")) {
                srcs.forEach { (n, _) -> running.remove(n); away.put(n, "Not allowed") }
                state.put("away", away); main.post { update() }
            }
        }
        // What each read showed last time comes first, so the screen opens full;
        // the fresh answers replace it a moment later.
        if (remember(srcs)) recompute()
        srcs.forEach { (name, src) -> h.post { begin(name, src, h) } }
        effects(h)
        // Rules are checked on a clock too, not only when a reading comes in:
        // a light sensor says nothing while the light stays the same.
        main.removeCallbacks(ruleTick); main.postDelayed(ruleTick, 250)
    }

    private val ruleTick: Runnable = object : Runnable {
        override fun run() { if (bg == null) return; rules(); whenRun(fresh = false); main.postDelayed(this, 250) }
    }

    // The first call of a source goes through Boldly's engine, so it asks the
    // person once; the takes after it are the same ability, called directly.
    private fun begin(name: String, src: JSONObject, h: Handler) {
        if (name !in running) return
        // The last screen's streams stop first, so a new watch isn't undone by an old stop.
        runCatching { stopping?.join(3000) }
        val group = src.optString("watch")
        val first = if (group.isNotEmpty()) "$group.watch" else src.optString("read")
        val with = filled(src.optJSONObject("with"))
        val r = Engine.of(this).run(first, with, "view")
        if (!r.ok) { away.put(name, r.error ?: "away"); state.put("away", away); main.post { update() }; return }
        if (away.remove(name) != null) { state.put("away", away); main.post { update() } }
        // The first answer shows straight away, not only after the next tick
        // (Videos asks every 30 s to 10 min, so it looked unlinked until then).
        if (group.isEmpty()) (r.value as? JSONObject)?.let { synchronized(raw) { raw.put(name, it) }; recompute(); keepAnswer(name, src, it) }
        val every = src.optLong("every", if (group.isNotEmpty()) 120 else 1000).coerceAtLeast(50)
        val again = with
        val tick = object : Runnable {
            override fun run() {
                if (name !in running) return
                val v = if (group.isNotEmpty()) verbs["$group.take"] else verbs[first]
                val got = runCatching { v?.run?.invoke(if (group.isNotEmpty()) JSONObject() else again) }.getOrElse { e -> away.put(name, e.message ?: "away"); null }
                (got as? JSONObject)?.let { g ->
                    away.remove(name)
                    if (group.isEmpty()) keepAnswer(name, src, g)
                    synchronized(raw) {
                        // Streams: keep the newest samples when a take came back empty.
                        val keep = raw.optJSONObject(name)
                        if (keep != null && g.optJSONObject("streams")?.let { s -> s.keys().asSequence().all { (s.optJSONObject(it)?.optJSONArray("samples")?.length() ?: 0) == 0 } } == true) return@synchronized
                        if (keep != null && g.has("frames") && (g.optJSONArray("frames")?.length() ?: 0) == 0) return@synchronized
                        raw.put(name, g)
                    }
                    recompute()
                }
                h.postDelayed(this, every)
            }
        }
        h.postDelayed(tick, if (group.isNotEmpty()) every else every)
    }

    // Last answers of read sources, per app, source and "with": kept in memory
    // and in the app's cache folder, so a screen opens with what it showed before.
    private var askedAll = false

    // Sources marked "ahead: true" are read once when the app opens, whatever
    // screen is showing, so the next screen (all films, say) opens full too.
    private fun ahead() {
        val live = spec.optJSONObject("live") ?: return
        val names = live.keys().asSequence().filter { live.optJSONObject(it)?.optBoolean("ahead") == true }.toList()
        if (names.isEmpty()) return
        Thread {
            names.forEach { n ->
                val src = live.getJSONObject(n)
                val r = Engine.of(this).run(src.optString("read"), filled(src.optJSONObject("with")), "view")
                (r.value as? JSONObject)?.takeIf { r.ok }?.let { keepAnswer(n, src, it); warm(it) }
            }
        }.start()
    }

    // The pictures a kept answer names, fetched into the picture cache.
    private fun warm(v: JSONObject) {
        val list = v.optJSONArray("media") ?: return
        for (i in 0 until minOf(list.length(), 24)) list.optJSONObject(i)?.let { o ->
            listOf("poster", "still").mapNotNull { o.optString(it).takeIf { r -> r.startsWith("jf:") } }.forEach { casa.cassidy.boldly.Pictures.load(this, it, 480) { } }
        }
    }

    // Every capability the app's files name: its sources, the run actions on
    // its screens, and what its player reads (player.cue).
    private fun everything(): List<String> {
        val out = LinkedHashSet<String>()
        spec.optJSONObject("live")?.let { l -> l.keys().forEach { k -> l.optJSONObject(k)?.let { s ->
            s.optString("watch").takeIf { it.isNotEmpty() }?.let { out.add("$it.watch") } ?: s.optString("read").takeIf { it.isNotEmpty() }?.let(out::add)
        } } }
        fun walk(v: Any?) {
            when (v) {
                is JSONObject -> {
                    if (v.optString("name") == "run") v.optJSONObject("context")?.optString("name")?.takeIf { it.isNotEmpty() }?.let(out::add)
                    v.keys().forEach { walk(v.get(it)) }
                }
                is JSONArray -> for (i in 0 until v.length()) walk(v.get(i))
            }
        }
        walk(spec.optJSONObject("screens")); walk(spec.optJSONObject("view"))
        runCatching { AppView.part(AppView.dir(this, appName), "player")?.let { AppView.read(it) } }.getOrNull()?.let { p ->
            p.keys().forEach { k -> p.optJSONObject(k)?.optString("read")?.takeIf { it.isNotEmpty() }?.let(out::add) }
        }
        return out.toList()
    }

    private fun answerKey(name: String, src: JSONObject) = "$name ${filled(src.optJSONObject("with"))}"
    private fun answers(): JSONObject = shown.getOrPut(appName) {
        runCatching { JSONObject(answersFile().readText()) }.getOrElse { JSONObject() }
    }
    private fun answersFile() = File(cacheDir, "boldly-answers/$appName.json")

    private fun remember(srcs: List<Pair<String, JSONObject>>): Boolean {
        val a = answers()
        var any = false
        synchronized(raw) {
            srcs.forEach { (n, s) -> if (s.optString("watch").isEmpty()) a.optJSONObject(answerKey(n, s))?.let { raw.put(n, it); any = true } }
        }
        return any
    }

    private fun keepAnswer(name: String, src: JSONObject, v: JSONObject) {
        // Fast readings (a sensor each second) are fresh anyway: only slow lists are kept.
        if (src.optLong("every", 1000) < 10_000) return
        val a = answers()
        val k = answerKey(name, src)
        synchronized(a) {
            if (a.optJSONObject(k)?.toString() == v.toString()) return
            a.put(k, v)
            runCatching { answersFile().apply { parentFile?.mkdirs() }.writeText(a.toString()) }
        }
    }

    // A source's "with", where "/state/x" is the screen's state now (the
    // series picked on the last screen, say).
    private fun filled(w: JSONObject?): JSONObject {
        val out = JSONObject()
        w?.keys()?.forEach { k -> val v = w.get(k); out.put(k, if (v is String && v.startsWith("/state/")) at(v) ?: JSONObject.NULL else v) }
        return out
    }

    private fun recompute() {
        val vs = spec.optJSONObject("values") ?: JSONObject()
        val out = JSONObject()
        synchronized(raw) { vs.keys().forEach { k -> runCatching { lens.make(vs.getJSONObject(k), k, raw, out, state) }.getOrNull()?.let { out.put(k, it) } } }
        main.post { values = out; update(); rules(); whenRun(fresh = true) }
    }

    private fun update() = binds.toList().forEach { runCatching { it() } }

    private fun stopLive() {
        val live = spec.optJSONObject("live")
        val was = running.toList(); running.clear()
        val h = bg; val t = worker
        bg = null; worker = null
        h?.removeCallbacksAndMessages(null)
        if (live != null) stopping = Thread {
            was.forEach { n -> live.optJSONObject(n)?.optString("watch")?.takeIf { it.isNotEmpty() }?.let { g -> runCatching { verbs["$g.stop"]?.run?.invoke(JSONObject()) } } }
        }.also { it.start() }
        t?.quitSafely()
        synchronized(raw) { raw.keys().asSequence().toList().forEach { raw.remove(it) } }
        held.clear()
        values = JSONObject()
    }

    override fun onPause() { super.onPause(); stopLive(); keep() }
    override fun onResume() { super.onResume(); if (::spec.isInitialized && running.isEmpty()) startLive() }

    // ---- Buzz and click -----------------------------------------------------------

    private val tone by lazy { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 60) }.getOrNull() }

    // "effects": [{ "if": "/state/buzz", "buzz": 30, "rate": {path}, "min": 1, "max": 12 }, { "click": true, ... }]
    // rate maps a value between min and max to 1..12 a second; "when" above "than" only.
    private fun effects(h: Handler) {
        val list = screenSpec().optJSONArray("effects") ?: return
        for (i in 0 until list.length()) {
            val e = list.optJSONObject(i) ?: continue
            val loop = object : Runnable {
                override fun run() {
                    if (bg !== h) return
                    val on = !e.has("if") || truthy(at(e.optString("if")))
                    val v = (at(e.opt("rate")) as? Number)?.toFloat()
                    val lo = e.optDouble("min", 0.0).toFloat(); val hi = e.optDouble("max", 100.0).toFloat()
                    if (on && v != null && v > lo) {
                        if (e.has("buzz")) haptic(e.optInt("buzz", 20).toLong())
                        if (e.optBoolean("click")) tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 20)
                    }
                    val f = if (v == null) 0f else ((v - lo) / (hi - lo)).coerceIn(0f, 1f)
                    h.postDelayed(this, (1000 / (1 + 11 * f)).toLong().coerceAtLeast(80))
                }
            }
            h.postDelayed(loop, 400)
        }
    }

    private fun haptic(ms: Long) = runCatching { getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)) }

    private fun haptic(ms: Int) = haptic(ms.toLong())

    // ---- Rules: act on a live value ---------------------------------------------
    // "rules": [{ "if": "/state/auto", "when": {"path": "/v/lux"}, "below": 10, "for": "2s", "run": "torch.on" },
    //           { "if": "/state/auto", "when": {"path": "/v/lux"}, "above": 40, "for": "2s", "run": "torch.off" }]
    // A rule runs its action once each time its condition starts holding (and
    // has held "for" that long), not again until it stops holding: two rules
    // with a gap between "below" and "above" never flicker. In app.json (all
    // screens) or a screen's file. Its switch asks once, when it's turned on,
    // for every action its rules run; turning it off or leaving the app ends
    // that. Rules run only while the app is on screen, like its live sources.

    private class Held(var since: Long = 0, var fired: Boolean = false)
    private val held = HashMap<JSONObject, Held>()
    private val granted = HashSet<String>()

    private fun allRules(): List<JSONObject> = listOfNotNull(spec.optJSONArray("rules"), screenSpec().optJSONArray("rules"))
        .flatMap { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }

    private fun rules() {
        val now = android.os.SystemClock.uptimeMillis()
        for (r in allRules()) {
            val h = held.getOrPut(r) { Held() }
            val on = (!r.has("if") || truthy(at(r.optString("if"))))
            val v = (at(r.opt("when")) as? Number)?.toDouble()
            // "below"/"above" may be a number or a path ({"path": "/state/dark"}), so a screen can change them.
            val below = (at(r.opt("below")) as? Number)?.toDouble(); val above = (at(r.opt("above")) as? Number)?.toDouble()
            val yes = on && v != null && (below == null || v < below) && (above == null || v > above) && (below != null || above != null)
            if (!yes) { h.since = 0; h.fired = false; continue }
            if (h.since == 0L) h.since = now
            val wait = r.optString("for").takeIf { it.isNotEmpty() }?.let { runCatching { Blocks.duration(it) }.getOrNull() } ?: 0L
            val name = r.optString("run"); val with = r.optJSONObject("with") ?: JSONObject()
            if (h.fired || now - h.since < wait) continue
            // A switched rule acts only once its switch's one ask was answered.
            if (r.has("if") && name !in granted) continue
            h.fired = true
            Thread {
                val res = Engine.of(this).run(name, with, "rule")
                if (!res.ok) main.post { android.widget.Toast.makeText(this, res.error ?: "Not done", android.widget.Toast.LENGTH_SHORT).show() }
            }.start()
        }
    }

    // A switch that rules depend on: ask once for their actions when it turns on.
    private fun switched(key: String) {
        val names = (allRulesEverywhere().filter { it.optString("if") == "/state/$key" }.map { it.optString("run") } +
            routines().filter { it.value.optString("while") == key }.flatMap { calls(it.value.optJSONObject("file")) }).filter { it.isNotEmpty() }.distinct()
        if (names.isEmpty()) return
        if (!state.optBoolean(key)) { Engine.of(this).unpermit(names); granted.removeAll(names.toSet()); return }
        Thread {
            val ok = Engine.of(this).permit(names, spec.optString("title", "This app") + ": " + key, "rule")
            main.post {
                if (ok) { granted.addAll(names); rules() } else { state.put(key, false); update() }
            }
        }.start()
    }

    private fun allRulesEverywhere(): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        spec.optJSONArray("rules")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(out::add) }
        spec.optJSONObject("screens")?.let { sc -> sc.keys().forEach { k -> sc.optJSONObject(k)?.optJSONArray("rules")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(out::add) } } }
        return out
    }

    // ---- Routines: Subroutine that runs on the app's readings -------------------
    // app.cue: routines: {"by-light": {while: "auto", with: {dark: "/state/dark", bright: "/state/bright"}}}
    // runs apps/<app>/routines/by-light.cue, which starts "when sensors.light as light",
    // on each new light reading while state.auto is on, with its with values
    // read from state. A "for 2s" that is waiting runs it again when it comes
    // due, though no reading comes (a light sensor is quiet while the light is
    // steady). Its switch asks once for what it acts on, as rules do. It
    // remembers its for and once only while the app is open.

    private val routineMemory = object : Engine.Memory {
        val m = HashMap<String, String>()
        override fun get(k: String) = synchronized(m) { m[k] }
        override fun put(k: String, v: String?) { synchronized(m) { if (v == null) m.remove(k) else m[k] = v } }
    }
    private val dueAt = HashMap<String, Long>()
    private val runs = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var routinesRead: Map<String, JSONObject>? = null

    // Each routine the app names, with its file read (under "file").
    private fun routines(): Map<String, JSONObject> = routinesRead ?: run {
        val out = LinkedHashMap<String, JSONObject>()
        spec.optJSONObject("routines")?.let { rs -> rs.keys().forEach { n ->
            val f = File(AppView.dir(this, appName), "routines/$n.cue")
            runCatching { casa.cassidy.boldly.Cue.loose(f.readText()) }
                .onSuccess { out[n] = JSONObject(rs.optJSONObject(n)?.toString() ?: "{}").put("file", it) }
                .onFailure { e -> main.post { android.widget.Toast.makeText(this, "routines/$n.cue: ${e.message}", android.widget.Toast.LENGTH_LONG).show() } }
        } }
        out.also { routinesRead = it }
    }

    private fun calls(o: Any?): List<String> = when (o) {
        is JSONObject -> listOfNotNull(o.optString("call").takeIf { it.isNotEmpty() }) + o.keys().asSequence().flatMap { calls(o.opt(it)) }
        is JSONArray -> (0 until o.length()).flatMap { calls(o.opt(it)) }
        else -> emptyList()
    }

    // The reading an event gives: sensors.<kind> from the screen's running
    // sensor stream ({lux} for light, {field} for magnet, {value} otherwise).
    private fun reading(event: String): JSONObject? {
        val kind = event.removePrefix("sensors.").takeIf { event.startsWith("sensors.") } ?: return null
        val live = spec.optJSONObject("live") ?: return null
        val src = running.firstOrNull { n -> live.optJSONObject(n)?.let { it.optString("watch") == "sensors" && kind in it.optJSONObject("with")?.optString("sensors").orEmpty().split(',') } == true } ?: return null
        val out = JSONObject()
        val v = synchronized(raw) {
            runCatching { lens.make(JSONObject().put("from", src).put("do", if (kind == "magnet") "magnitude" else "last").put("of", kind), "x", raw, out, state) }.getOrNull()
        } as? Number ?: return null
        return JSONObject().put(when (kind) { "light" -> "lux"; "magnet" -> "field"; else -> "value" }, v)
    }

    private fun whenRun(fresh: Boolean) {
        val now = System.currentTimeMillis()
        for ((n, r) in routines()) {
            val sw = r.optString("while")
            if (sw.isNotEmpty() && (!state.optBoolean(sw) || calls(r.optJSONObject("file")).any { it !in granted })) { dueAt.remove(n); continue }
            if (!fresh && (dueAt[n] ?: Long.MAX_VALUE) > now) continue
            val file = r.optJSONObject("file") ?: continue
            val w = file.optJSONObject("start")?.optJSONObject("when") ?: continue
            val got = reading(w.optString("event")) ?: continue
            val args = JSONObject().put(w.optString("as").ifEmpty { "event" }, got)
            r.optJSONObject("with")?.let { wi -> wi.keys().forEach { k -> args.put(k, at(wi.opt(k))) } }
            dueAt.remove(n)
            runs.execute {
                val res = Engine.of(this).runWith(file, args, routineMemory, "app:$appName", now)
                main.post {
                    res.due?.let { dueAt[n] = it }
                    // Said once, not on every reading.
                    if (!res.ok && said.add(res.error ?: "")) android.widget.Toast.makeText(this, res.error ?: "Not done", android.widget.Toast.LENGTH_SHORT).show()
                    if (res.ok) said.clear()
                }
            }
        }
    }
    private val said = HashSet<String>()

    override fun onDestroy() { super.onDestroy(); runs.shutdown(); tone?.release(); if (granted.isNotEmpty()) Engine.of(this).unpermit(granted.toList()) }
}

