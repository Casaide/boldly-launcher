package casa.cassidy.boldly

import android.content.Context
import android.graphics.Color
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// What home.json, dock.json and theme.json say, read into plain values.
// The raw JSON is kept, so hand changes can be written back without losing
// keys Claude added.
class Setup(
    val home: JSONObject,
    val dock: JSONObject,
    val theme: JSONObject,
    // Whether the phone is in dark mode, for theme.json "look": "auto".
    val night: Boolean = false,
) {
    // "auto" (follows the phone), "light" or "dark".
    val mode get() = theme.optString("look", "auto").takeIf { it in listOf("auto", "light", "dark") } ?: "auto"
    val dark get() = mode == "dark" || (mode == "auto" && night)
    // The keys in use: theme.json's, with its "dark" object over them in dark.
    private val t: JSONObject get() = if (!dark) theme else JSONObject(theme.toString()).also { m ->
        DARK.forEach { (k, v) -> m.put(k, v) }
        theme.optJSONObject("dark")?.let { d -> d.keys().forEach { m.put(it, d.get(it)) } }
    }
    fun withNight(n: Boolean) = Setup(home, dock, theme, n)
    val clock get() = home.optJSONObject("clock")?.optBoolean("show", true) ?: true
    val hours get() = home.optJSONObject("clock")?.optInt("hours", 24) ?: 24
    val date get() = home.optBoolean("date", true)
    // Catch-up's line under the date; `catchup: false` hides it.
    val catchup get() = home.optBoolean("catchup", true)
    val items: List<Any> get() = (home.optJSONArray("items") ?: home.optJSONArray("apps") ?: JSONArray()).list()
    val cards: List<Pair<String?, String>> get() = (home.optJSONArray("cards") ?: JSONArray()).list().filterIsInstance<JSONObject>()
        .mapNotNull { c -> c.optString("text").takeIf { it.isNotBlank() }?.let { (c.optString("title").takeIf { t -> t.isNotBlank() }) to it } }.take(4)
    // Pages beside home, nearest first: home.cue pages {left: [...], right: [...]}.
    // Without a "pages" key there's one on the left, "glance".
    fun pages(side: String): List<String> {
        val p = home.opt("pages") as? JSONObject ?: return if (side == "left" && !home.has("pages")) listOf("glance") else emptyList()
        return (p.optJSONArray(side) ?: JSONArray()).list().filterIsInstance<String>().distinct().take(3)
    }
    val dockApps: List<String> get() = (dock.optJSONArray("apps") ?: JSONArray()).list().filterIsInstance<String>().take(5)
    val dockLabels get() = dock.optBoolean("labels", true)
    val background get() = t.optString("background", "strands/flight")
    val morning get() = t.optString("morning", "strands/calm")
    // Where home sits in a wide background, 0 (left edge) to 1 (right edge).
    val focus get() = t.optDouble("focus", 0.5).toFloat().takeIf { !it.isNaN() }?.coerceIn(0f, 1f) ?: 0.5f
    // Whether the background slides across the pages beside home.
    val spread get() = t.optBoolean("spread", true)
    val look get(): Look {
        val base = if (dark) Look.NIGHT else Look.DEFAULT
        val ink = colour("ink", base.ink)
        // Text must read on cards and paper: a light card left over in dark
        // (or a dark one in light) gives way to the look's own.
        fun readable(c: Int, fallback: Int) = if (contrast(c, ink) < 3.0) fallback else c
        return Look(readable(colour("paper", base.paper), base.paper), ink, colour("accent", base.accent), readable(colour("card", base.card), base.card), colour("muted", base.soft), dark)
    }
    fun motion(moment: String) = theme.optJSONObject("motion")?.optString(moment) ?: mapOf("install" to "burst", "morning" to "gentle", "unlock" to "none")[moment]

    private fun lum(c: Int): Double {
        fun ch(v: Int) = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch(Color.red(c)) + 0.7152 * ch(Color.green(c)) + 0.0722 * ch(Color.blue(c))
    }
    private fun contrast(a: Int, b: Int): Double { val x = lum(a); val y = lum(b); return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05) }

    private fun colour(key: String, default: Int) = runCatching { Color.parseColor(t.getString(key)) }.getOrDefault(default)

    companion object {
        // Boldly's dark look, for every key theme.json's "dark" leaves out.
        // Its light colours never carry into dark.
        val DARK = mapOf(
            "background" to "strands/flight-night", "morning" to "strands/calm-night",
            "paper" to "#121A33", "card" to "#1F2849", "ink" to "#EEF1FA", "muted" to "#B4BDD8", "accent" to "#7DB3FF",
        )
    }
}

// Boldly's own files, written in plain CUE: <name>.cue. A <name>.json from
// before is read as it is (JSON is CUE too) and becomes <name>.cue the first
// time it's saved, with Undo. When both are there, the .cue is used.
val STEMS = listOf("home", "dock", "theme", "menu", "agents", "maps", "catchup")
val FILES = STEMS.map { "$it.cue" }
// Written for programs, not people: these stay JSON.
val MACHINE = setOf("status", "apps", "capabilities")
fun stem(name: String) = name.removeSuffix(".json").removeSuffix(".cue")
private val WIDGET_FILE = Regex("^widgets/[\\w-]+\\.(json|cue)$")
// The first glance page, from builds that left an empty seed mark.
private val FIRST_PAGES = mapOf("glance.cue" to """// The page to the left of home: swipe right on home to see it.
// GUIDE.md ("Pages") explains every field. Add your weather or news
// app's widget with "Add a widget" at the bottom of the page, or here:
// {android: "<package>"} (take it from apps.json) and tap Add widget.
title: "Glance"
items: [
	{search: "web"},
	{widget: "today", rows: 2},
	{widget: "music"},
]
""")

// Pages beside home: pages/<name>.cue, listed in home.cue "pages".
val PAGE_FILE = Regex("^pages/[\\w-]+\\.(json|cue)$")

fun JSONArray.list(): List<Any> = (0 until length()).map { get(it) }

// The Boldly folder on the phone: Android/data/casa.cassidy.boldly/files/boldly.
// Seeds come from assets on first start; GUIDE.md is refreshed every start.
// A file that can't be read keeps its last good copy, and status.json says
// why. Saving any file reloads home within a moment.
// early: right after a restart, shared storage (where the folder lives)
// isn't up yet and anything touching it waits, sometimes for seconds. An
// early Folder reads Boldly's own files from the last good copies kept in
// app storage instead (widgets and pages too), writes nothing, and becomes
// a full one when open() returns.
class Folder(private val context: Context, early: Boolean = false) {
    @Volatile var early = early
        private set
    @Volatile var dir: File = if (early) File(where(context)) else external()
        private set
    private fun external() = File(context.getExternalFilesDir(null) ?: context.filesDir, "boldly").also { keepWhere(context, it) }

    // Waits for shared storage (never on the main thread), then reads the folder itself.
    fun open() { dir = external(); early = false }

    // A Boldly widget's file, or the copy kept from the last time it was read.
    fun widget(name: String): JSONObject? {
        val kept = File(good, "widget-$name.json")
        if (early) return runCatching { JSONObject(kept.readText()) }.getOrNull()
        val o = runCatching { Cue.parse(file("widgets/$name").readText()) }.getOrNull() ?: return null
        runCatching { val t = o.toString(); if (!kept.exists() || kept.readText() != t) kept.writeText(t) }
        return o
    }

    companion object {
        // Where the folder was last time, kept in app storage so an early
        // Folder knows the path without asking shared storage.
        private fun whereFile(c: Context) = File(c.filesDir, "boldly-good/where")
        fun where(c: Context): String = runCatching { whereFile(c).readText() }.getOrNull() ?: File(c.filesDir, "boldly").path
        fun known(c: Context) = whereFile(c).exists()
        private fun keepWhere(c: Context, dir: File) { runCatching { if (where(c) != dir.path || !known(c)) { whereFile(c).parentFile?.mkdirs(); whereFile(c).writeText(dir.path) } } }

        // Files a person may change: Boldly's own, widgets, routines, apps.
        fun writable(id: String): Boolean = (stem(id) in STEMS && (id.endsWith(".cue") || id.endsWith(".json"))) ||
            Regex("^widgets/[\\w-]+\\.(cue|json)$").matches(id) ||
            PAGE_FILE.matches(id) ||
            Regex("^routines/[a-z0-9][\\w-]{0,40}\\.cue$").matches(id) ||
            Regex("^apps/[a-z0-9][a-z0-9-]{0,40}/(?:[\\w-]+/)?[\\w-]+\\.(json|cue)$").matches(id) ||
            Regex("^plugins/[a-z][a-z0-9-]{0,30}/(?:plugin\\.cue|[\\w-]{1,40}\\.js)$").matches(id)
    }

    // Every file in the folder, for Terminal's `boldly files`.
    fun all(): JSONArray = JSONArray(dir.walkTopDown().filter { it.isFile && !it.name.startsWith(".") && it.parentFile?.name?.startsWith(".") != true }.sortedBy { it.path }.map { f ->
        val rel = f.relativeTo(dir).path
        JSONObject().put("path", rel).put("size", f.length()).put("at", f.lastModified()).put("writable", writable(rel))
            .apply { if (rel.endsWith(".json") && File(dir, stem(rel) + ".cue").exists()) put("leftOver", true) }
    }.toList())
    private val good = File(context.filesDir, "boldly-good")
    private val main = Handler(Looper.getMainLooper())
    private var observer: FileObserver? = null
    private val problems = mutableMapOf<String, String>()

    // Fills in what's missing and updates untouched examples. The examples
    // only change with a new build, so once a build has seeded and Boldly's
    // own files are all there, a start skips it: right after a restart,
    // reading shared storage is slow and home waits for it.
    fun seed() {
        val build = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode }.getOrDefault(0L).toString()
        // Kept in the folder itself, so a folder swapped for another (or emptied) is seeded again.
        val stamp = File(dir, ".seeded")
        if (runCatching { stamp.readText() }.getOrNull() == build && STEMS.all { File(dir, "$it.cue").exists() || File(dir, "$it.json").exists() }) return
        seedAll()
        runCatching { stamp.writeText(build) }
    }

    private fun seedAll() {
        dir.mkdirs()
        good.mkdirs()
        File(dir, "widgets").mkdirs()
        File(dir, "pages").mkdirs()
        val assets = context.assets
        // A menu nobody changed from an older Boldly gets today's default.
        // Testing tools stay as they were.
        val dev = runCatching { load("menu").takeIf { Menus.untouched(it) }?.optBoolean("dev", false) }.getOrNull()
        if (dev != null) { File(dir, "menu.json").delete(); File(dir, "menu.cue").delete() }
        for (s in STEMS) {
            if (!File(dir, "$s.cue").exists() && !File(dir, "$s.json").exists()) {
                var text = assets.open("boldly/$s.cue").use { it.readBytes().decodeToString() }
                // A Play build starts with the testing tools off.
                if (s == "menu" && (dev == false || dev == null && context.resources.getBoolean(R.bool.play))) text = text.replace(Regex("(?m)^dev: true$"), "dev: false")
                File(dir, "$s.cue").writeText(text)
            }
        }
        // Example widgets: copied once; later updated only while nobody has
        // changed them (the copy still matches what was seeded).
        assets.list("boldly/widgets")?.forEach { name ->
            val f = File(dir, "widgets/$name")
            // An example seeded as .json by an older build, never changed: the .cue replaces it.
            val oldJson = File(dir, "widgets/${stem(name)}.json")
            val oldMark = File(good, "seeded-${stem(name)}.json")
            if (name.endsWith(".cue") && oldJson.exists() && oldMark.exists() && (oldMark.length() == 0L || oldJson.readText() == oldMark.readText())) { oldJson.delete(); oldMark.delete() }
            if (name.endsWith(".cue") && oldJson.exists()) return@forEach
            val mark = File(good, "seeded-$name")
            val seed = assets.open("boldly/widgets/$name").use { it.readBytes().decodeToString() }
            // Older builds left an empty mark: then untouched means written
            // at the same moment as the mark.
            val untouched = f.exists() && mark.exists() &&
                (if (mark.length() > 0) f.readText() == mark.readText() else kotlin.math.abs(f.lastModified() - mark.lastModified()) < 5000)
            if ((!f.exists() && !mark.exists()) || (untouched && f.readText() != seed)) {
                f.writeText(seed)
                mark.writeText(seed)
            }
        }
        // Example pages: copied once and not again after they're deleted;
        // updated later only while nobody has changed them.
        assets.list("boldly/pages")?.forEach { name ->
            val f = File(dir, "pages/$name")
            val mark = File(good, "seeded-page-$name")
            val seed = assets.open("boldly/pages/$name").use { it.readBytes().decodeToString() }
            val was = if (mark.exists()) mark.readText().ifEmpty { FIRST_PAGES[name].orEmpty() } else null
            val untouched = f.exists() && was != null && f.readText() == was
            if ((!f.exists() && !File(dir, "pages/${stem(name)}.json").exists() && !mark.exists()) || (untouched && f.readText() != seed)) {
                f.writeText(seed)
                mark.writeText(seed)
            }
        }
        assets.open("boldly/GUIDE.md").use { inp -> File(dir, "GUIDE.md").outputStream().use { inp.copyTo(it) } }
    }

    fun read(night: Boolean = false): Setup = Setup(load("home"), load("dock"), load("theme"), night)

    // A page beside home (pages/<name>.cue), or null when there's none.
    // A page that can't be read keeps its last good copy, like the others.
    fun page(name: String): JSONObject? {
        if (!Regex("^[\\w-]+$").matches(name)) return null
        if (early) return runCatching { JSONObject(File(good, "page-$name.json").readText()) }.getOrNull()
        val f = File(dir, "pages/$name.cue").takeIf { it.exists() } ?: File(dir, "pages/$name.json").takeIf { it.exists() } ?: return null
        val last = File(good, "page-$name.json")
        return runCatching { Cue.parse(f.readText()) }
            .onSuccess { o -> runCatching { last.writeText(o.toString(2)) }; problems.remove("pages/${f.name}") }
            .getOrElse { e ->
                problems["pages/${f.name}"] = "Couldn't read pages/${f.name} (${e.message}); using the last copy that worked."
                runCatching { JSONObject(last.readText()) }.getOrNull()
            }
    }

    // menu.cue: what the hold menus hold.
    fun menu(): JSONObject = load("menu")

    // catchup.cue: how catch-up sorts and what it leaves out.
    fun catchup(): JSONObject = load("catchup")

    // The file a name means now: "home", "home.json", "widgets/x" all find
    // the .cue when there is one, else the .json, else where the .cue goes.
    fun file(name: String): File {
        val s = stem(name)
        val cue = File(dir, "$s.cue")
        if (cue.exists()) return cue
        return File(dir, "$s.json").takeIf { it.exists() } ?: cue
    }

    private fun load(name: String): JSONObject {
        val last = File(good, stem(name) + ".json")
        if (early) return runCatching { JSONObject(last.readText()) }.getOrElse { Cue.parse(context.assets.open("boldly/${stem(name)}.cue").bufferedReader().readText()) }
        val f = file(name)
        return runCatching { Cue.parse(f.readText()) }
            .onSuccess { last.writeText(it.toString(2)); problems.remove(f.name) }
            .getOrElse { e ->
                problems[f.name] = "Couldn't read ${f.name} (${e.message}); using the last copy that worked."
                runCatching { JSONObject(last.readText()) }.getOrElse { Cue.parse(context.assets.open("boldly/${stem(name)}.cue").bufferedReader().readText()) }
            }
    }

    // A new page, pages/<name>.cue, listed on one side of home. Undo takes it away.
    @Synchronized
    fun addPage(name: String, side: String, text: String, note: String) {
        snapshot(note, listOf("pages/$name.cue"))
        File(dir, "pages").mkdirs()
        File(dir, "pages/$name.cue").writeText(text)
        sides { it[side] = it.getValue(side) + name }
    }

    // Takes a page off home. Its file stays in pages/, so Undo brings it back as it was.
    @Synchronized
    fun removePage(name: String, note: String) {
        snapshot(note)
        sides { m -> m.keys.toList().forEach { k -> m[k] = m.getValue(k) - name } }
    }

    // home.cue "pages", changed and written back with its comments.
    private fun sides(change: (MutableMap<String, List<String>>) -> Unit) {
        val setup = read()
        val m = mutableMapOf("left" to setup.pages("left"), "right" to setup.pages("right"))
        change(m)
        val home = load("home")
        home.put("pages", (home.optJSONObject("pages") ?: JSONObject()).put("left", JSONArray(m["left"])).put("right", JSONArray(m["right"])))
        write("home", home)
    }

    // Writes one file the way Claude would, keeping its other keys and the
    // person's comments. Boldly's own files are written as .cue; a .json
    // from before is turned into one, which Undo can take back.
    fun write(name: String, json: JSONObject) {
        val s = stem(name)
        if (s in MACHINE) {
            val tmp = File(dir, ".$s.json.tmp"); tmp.writeText(json.toString(2)); tmp.renameTo(File(dir, "$s.json")); return
        }
        val was = file(s)
        val notes = if (was.exists()) Cue.notes(was.readText()) else emptyMap()
        val to = File(dir, "$s.cue")
        if (was.name.endsWith(".json")) synchronized(this) { snapshot("Turned ${was.name} into ${to.name}", listOf(to.relativeTo(dir).path)) }
        to.parentFile?.mkdirs()
        val tmp = File(to.parentFile, ".${to.name}.tmp")
        tmp.writeText(Cue.write(json, notes))
        tmp.renameTo(to)
        if (was.name.endsWith(".json")) was.delete()
    }

    // Both kinds of the same file: the .cue is used, the .json left over.
    fun leftOver(): List<String> = (STEMS + listOf("widgets", "pages").flatMap { d -> File(dir, d).listFiles().orEmpty().map { "$d/" + stem(it.name) }.distinct() })
        .filter { File(dir, "$it.cue").exists() && File(dir, "$it.json").exists() }
        .map { "$it.json is left over: $it.cue is the one Boldly uses" }

    fun status(notes: List<String>) {
        val o = JSONObject()
        o.put("at", System.currentTimeMillis())
        o.put("problems", JSONObject(problems as Map<*, *>))
        o.put("notes", JSONArray(notes + leftOver()))
        runCatching { o.put("agents", Agents(context).status()) }
        write("status.json", o)
    }

    fun writeApps(apps: List<App>, roles: Map<String, String?>) {
        val o = JSONObject()
        o.put("apps", JSONArray(apps.map { JSONObject().put("label", it.label).put("pkg", it.pkg) }))
        o.put("roles", JSONObject(roles.mapValues { it.value ?: JSONObject.NULL } as Map<*, *>))
        write("apps.json", o)
    }

    // Everything Boldly can do, as the engine lists it: the one list Claude reads.
    fun writeCapabilities(list: JSONArray) = write("capabilities.json", JSONObject().put("capabilities", list))

    private val undoDir = File(context.filesDir, "boldly-undo")

    // Applies one file from outside (Open a file, a link): see applyAll.
    fun apply(name: String, text: String): String? = applyAll(mapOf(name to text))[name]

    // Applies files from outside the phone. Each name is "home.cue" (or
    // .json, or just "home"), dock, theme, menu, agents, "widgets/<name>",
    // or a file of an app or a routine. JSON or CUE; written as CUE. Every file is
    // checked first; the ones that pass are written after one Undo snapshot
    // of the folder. Returns each name's problem, or null when it was used.
    // Any thread.
    @Synchronized
    fun applyAll(files: Map<String, String>, note: String? = null): Map<String, String?> {
        val result = LinkedHashMap<String, String?>()
        val ok = LinkedHashMap<String, JSONObject>()
        // Apps' and routines' files are written as given (comments kept).
        val kept = LinkedHashMap<String, String>()
        val incoming = HashMap<String, String>()
        for ((name, text) in files) {
            val problem = when {
                // A routine in Subroutine's syntax is kept in the stored form (CUE).
                name.startsWith("routines/") -> runCatching {
                    if (RoutineText.stored(text.trim())) { Cue.loose(text); kept[name] = text }
                    else kept[name] = Cue.write(RoutineText.read(Engine.of(context).syntax, text, name.removePrefix("routines/").removeSuffix(".cue"), runCatching { Cue.loose(File(dir, name).readText()) }.getOrNull()))
                    null
                }.getOrElse { e -> "$name doesn't read as a routine (${e.message})." }
                // App files are CUE now (JSON is CUE too); routines inside may declare types.
                name.startsWith("apps/") -> runCatching { Cue.loose(text); kept[name] = text; null }.getOrElse { e -> "$name doesn't read (${e.message})." }
                // A plugin's files: plugin.cue must read; its script is kept as it is (Boldly checks the plugin when it lists it).
                writable(name) && name.startsWith("plugins/") -> runCatching { if (name.endsWith(".cue")) Cue.loose(text); kept[name] = text; null }.getOrElse { e -> "$name doesn't read (${e.message})." }
                !(stem(name) in STEMS || WIDGET_FILE.matches(name) || Regex("^widgets/[\\w-]+$").matches(name) || PAGE_FILE.matches(name) || Regex("^pages/[\\w-]+$").matches(name)) -> "$name isn't a file Boldly uses."
                else -> runCatching { Cue.parse(text) }.fold({ o -> ok[name] = o; incoming[name] = text; null }, { e -> "$name doesn't read (${e.message})." })
            }
            result[name] = problem
            if (problem != null) problems[name] = problem
        }
        if (ok.isNotEmpty() || kept.isNotEmpty()) {
            snapshot(note, kept.keys + ok.keys.map { stem(it) + ".cue" })
            kept.forEach { (name, t) ->
                val f = File(dir, name); f.parentFile?.mkdirs()
                val tmp = File(f.parentFile, ".${f.name}.tmp"); tmp.writeText(t); tmp.renameTo(f)
                problems.remove(name)
            }
            // The comments that came with it, and the old file's for fields it didn't comment.
            ok.forEach { (name, o) ->
                val was = file(name)
                val notes = (if (was.exists()) Cue.notes(was.readText()) else emptyMap()) + Cue.notes(incoming[name].orEmpty())
                val to = File(dir, stem(name) + ".cue")
                to.parentFile?.mkdirs()
                val tmp = File(to.parentFile, ".${to.name}.tmp")
                tmp.writeText(Cue.write(o, notes))
                tmp.renameTo(to)
                if (was.name.endsWith(".json")) was.delete()
                problems.remove(name)
            }
        }
        return result
    }

    // Keeps the folder as it is now so the next change can be undone; ten kept.
    private fun snapshot(note: String?, extra: Collection<String> = emptyList()) {
        val to = File(undoDir, System.currentTimeMillis().toString())
        to.mkdirs()
        note?.let { File(to, ".note").writeText(it) }
        // Apps' and routines' files: the old copy, or a mark that it's new (undo removes it).
        extra.forEach { n -> val f = File(dir, n); if (f.exists()) f.copyTo(File(to, n), true) else File(to, ".created").appendText(n + "\n") }
        STEMS.flatMap { listOf("$it.cue", "$it.json") }.forEach { n -> File(dir, n).takeIf { it.exists() }?.copyTo(File(to, n), true) }
        listOf("widgets", "pages").forEach { d -> File(dir, d).listFiles()?.filter { it.name.endsWith(".json") || it.name.endsWith(".cue") }?.forEach { it.copyTo(File(to, "$d/${it.name}"), true) } }
        undoDir.listFiles()?.sortedByDescending { it.name }?.drop(10)?.forEach { it.deleteRecursively() }
    }

    // What the last outside change did, in a few words, for the menu.
    val undoNote get() = undoDir.listFiles()?.maxByOrNull { it.name }?.let { File(it, ".note") }?.takeIf { it.exists() }?.readText()

    val canUndo get() = undoDir.listFiles()?.isNotEmpty() == true

    // How long ago the last undoable change was, in ms.
    val undoAge get() = undoDir.listFiles()?.maxOfOrNull { it.name.toLongOrNull() ?: 0L }?.let { System.currentTimeMillis() - it } ?: Long.MAX_VALUE

    // Deletes one of yours (routines/<name>.cue) and takes it off home, the
    // dock and All apps. One Undo puts all of it back.
    @Synchronized
    fun deleteRoutine(name: String, note: String) {
        snapshot(note, listOf("routines/$name.cue"))
        fun mine(v: Any?) = v is JSONObject && v.optString("routine") == name
        val home = load("home")
        listOf("items", "apps").forEach { k -> home.optJSONArray(k)?.let { a -> home.put(k, org.json.JSONArray((0 until a.length()).map { a.opt(it) }.filterNot(::mine))) } }
        home.optJSONArray("allApps")?.let { a -> home.put("allApps", org.json.JSONArray((0 until a.length()).map { a.opt(it) }.filter { it != name })) }
        write("home", home)
        val dock = load("dock")
        dock.optJSONArray("apps")?.let { a -> dock.put("apps", org.json.JSONArray((0 until a.length()).map { a.opt(it) }.filterNot(::mine))); write("dock", dock) }
        File(dir, "routines/$name.cue").delete()
    }

    // Puts a whole menu.cue in place, as written (comments too); Undo brings back the old one.
    @Synchronized
    fun replaceMenu(text: String, note: String) {
        snapshot(note)
        File(dir, "menu.json").delete()
        val to = File(dir, "menu.cue"); val tmp = File(dir, ".menu.cue.tmp")
        tmp.writeText(text); tmp.renameTo(to)
    }

    // Puts back the folder as it was before the last outside change.
    @Synchronized
    fun undo(): Boolean {
        val last = undoDir.listFiles()?.maxByOrNull { it.name } ?: return false
        File(last, ".created").takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() && !it.contains("..") }?.forEach { File(dir, it).delete() }
        last.walkTopDown().filter { it.isFile && it.name != ".note" && it.name != ".created" }.forEach { f ->
            val rel = f.relativeTo(last).path
            val dest = File(dir, rel)
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, ".${dest.name}.tmp")
            f.copyTo(tmp, true)
            tmp.renameTo(dest)
        }
        last.deleteRecursively()
        return true
    }

    // Calls back on the main thread, once per burst of saves.
    fun watch(changed: () -> Unit) {
        val reload = Runnable(changed)
        File(dir, "widgets").mkdirs()
        File(dir, "pages").mkdirs()
        observer = object : FileObserver(listOf(dir, File(dir, "widgets"), File(dir, "pages")), CLOSE_WRITE or MOVED_TO or DELETE) {
            override fun onEvent(event: Int, path: String?) {
                if (path == null || path.startsWith(".") || path == "status.json" || path == "apps.json" || path == "capabilities.json") return
                main.removeCallbacks(reload)
                main.postDelayed(reload, 250)
            }
        }.also { it.startWatching() }
    }
}
