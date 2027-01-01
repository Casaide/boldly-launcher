package casa.cassidy.boldly

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Boldly's files in and out of the phone, for when nothing syncs the folder.
// - setup() turns the whole folder into one Markdown file for "Share my
//   setup", so it can go to the Claude app or a chat in one piece.
// - read() takes a file opened with Boldly: that same Markdown (whole or
//   trimmed), a reply with ```json blocks under file names, one bare
//   home/dock/theme/widget .json, or one JSON object holding several.
// - changes() says in plain words what applying it would change, so nothing
//   from someone else lands unseen.
// The same format as Share my setup on every platform.
object Swap {
    private val ORDER = listOf("home.cue", "home.json", "dock.cue", "dock.json", "theme.cue", "theme.json", "menu.cue", "menu.json", "agents.cue", "agents.json", "GUIDE.md", "apps.json", "status.json")
    private val OURS = setOf("GUIDE.md", "apps.json", "status.json")
    private val MARK = Regex("^<!-- boldly:file ([\\w./-]+) -->$")
    private val NAMED = Regex("\\b((?:home|dock|theme|menu|agents)\\.(?:json|cue)|widgets/[\\w-]+\\.(?:json|cue)|pages/[\\w-]+\\.(?:json|cue)|apps/[a-z0-9][a-z0-9-]*/[\\w./-]+\\.json|routines/[\\w-]+\\.cue|GUIDE\\.md|apps\\.json|status\\.json)\\b")
    // Whole apps (apps/<name>/<file>.json, comments allowed), yours (routines/<name>.cue) and plugins (plugins/<name>/plugin.cue and its script).
    private val MADE = Regex("^(apps/[a-z0-9][a-z0-9-]{0,40}/(?:[\\w-]+/)?[\\w-]+\\.json|routines/[a-z0-9][\\w-]{0,40}\\.cue|plugins/[a-z][a-z0-9-]{0,30}/(?:plugin\\.cue|[\\w-]{1,40}\\.js))$")
    private val FENCE = Regex("^(`{3,})")
    private val FILE = Regex("^(home|dock|theme|menu|agents)(?:\\s*\\(\\d+\\)|-\\d+)?\\.(?:json|cue)$", RegexOption.IGNORE_CASE)
    private val WIDGET = Regex("^widgets/([\\w-]+)\\.(?:json|cue)$")
    private val PAGE = Regex("^pages/([\\w-]+)\\.(?:json|cue)$")
    private val KEYS = mapOf(
        "home" to setOf("clock", "date", "items", "apps", "cards", "pages"),
        "dock" to setOf("apps", "labels"),
        "menu" to setOf("items", "apps", "dev"),
        "theme" to setOf("background", "morning", "paper", "ink", "accent", "drift", "motion"),
    )

    class Read(val files: Map<String, String>, val skipped: List<String>, val pieces: JSONObject? = null)

    // ---- Anything an agent or a person shares ----------------------------
    // Plain text around blocks, blocks with or without paths, one bare file,
    // .txt/.md/.json, a zip of an app. Where no path is given, what a file is
    // comes from what's in it. Keys: "home", "dock", "theme", "menu",
    // "agents", "widgets/<n>", or a full path for apps/ and routines/.
    fun take(name: String, bytes: ByteArray): Read {
        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return zip(bytes)
        val text = tidy(bytes.decodeToString())
        val blocks = sections(text, unnamed = true).ifEmpty { listOf(name.substringAfterLast('/') to text) }
        val files = LinkedHashMap<String, String>()
        val skipped = ArrayList<String>()
        for ((n, body) in blocks) {
            val (key, why) = place(n, body)
            if (key != null) files[key] = body else why?.let { skipped += it }
        }
        if (files.isEmpty() && skipped.isEmpty()) skipped += "There's no file in it that Boldly can use"
        // Pieces of an app (live, values, rules, screens) with nowhere to go: kept, so they can join an app.
        val pieces = if (files.isEmpty()) blocks.mapNotNull { lenient(it.second) }.firstOrNull { o -> o.keys().asSequence().any { it in APP } } else null
        return Read(files, skipped, pieces)
    }

    private val APP = setOf("screens", "live", "rules", "values", "state")

    // Pieces joined into an app's app.cue (or app.json): objects merged key by key, rules added.
    fun join(app: JSONObject, pieces: JSONObject): JSONObject {
        pieces.keys().forEach { k ->
            val a = app.opt(k); val b = pieces.get(k)
            when {
                a is JSONObject && b is JSONObject -> b.keys().forEach { x -> a.put(x, b.get(x)) }
                a is JSONArray && b is JSONArray -> (0 until b.length()).forEach { a.put(b.get(it)) }
                else -> app.put(k, b)
            }
        }
        return app
    }

    private fun zip(bytes: ByteArray): Read {
        val files = LinkedHashMap<String, String>(); val skipped = ArrayList<String>()
        java.util.zip.ZipInputStream(bytes.inputStream()).use { z ->
            var e = z.nextEntry; var n = 0
            while (e != null && n < 64) {
                if (!e.isDirectory) {
                    n++
                    val path = e.name.replace('\\', '/')
                    val inner = Regex("(apps/.+|routines/.+|plugins/.+|widgets/.+|pages/.+|[^/]+)$").find(path.substringAfter("boldly/"))?.value ?: path
                    val body = tidy(z.readBytes().take(1_000_000).toByteArray().decodeToString())
                    val (key, why) = place(inner, body)
                    if (key != null) files[key] = body else why?.let { skipped += it }
                }
                e = z.nextEntry
            }
        }
        return Read(files, skipped)
    }

    // Smart quotes and Windows line ends, as phones and chats send them.
    private fun tidy(t: String) = t.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\u201C', '"').replace('\u201D', '"').replace('\u2018', '\'').replace('\u2019', '\'')

    // JSON as people and agents write it: // comments and trailing commas allowed.
    fun lenient(t: String): JSONObject? {
        val noComments = t.lines().joinToString("\n") { l ->
            var q = false; var i = 0; var cut = l.length
            while (i < l.length - 1) { val c = l[i]; if (c == '"' && (i == 0 || l[i - 1] != '\\')) q = !q; if (!q && c == '/' && l[i + 1] == '/') { cut = i; break }; i++ }
            l.substring(0, cut)
        }
        val noCommas = noComments.replace(Regex(",(\\s*[}\\]])"), "$1").trim().trimEnd(',')
        return runCatching { JSONObject(noCommas) }.getOrNull()
            // Pieces pasted without their outer braces: "live": {...}, "rules": [...]
            ?: if (noCommas.startsWith("\"")) runCatching { JSONObject("{$noCommas}") }.getOrNull() else null
            ?: runCatching { Cue.parse(t) }.getOrNull()
    }

    private fun slug(t: String, or: String) = t.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(30).ifEmpty { or }

    // Where one file goes: by its path when it has one, else by its contents.
    private fun place(n: String, body: String): Pair<String?, String?> {
        val path = n.trim().removePrefix("./")
        if (MADE.matches(path)) return path to null
        FILE.find(path.substringAfterLast('/'))?.let { return it.groupValues[1].lowercase() to null }
        WIDGET.find(path)?.let { return "widgets/${it.groupValues[1]}" to null }
        PAGE.find(path)?.let { return "pages/${it.groupValues[1]}" to null }
        if (path in OURS) return null to null
        // A routine in Subroutine's syntax: title "…" › battery.get › …
        if (!RoutineText.stored(body.trim())) runCatching { Syntax.parse(Syntax.Catalog { null }, body) }.getOrNull()?.takeIf { it.steps.length() > 0 }?.let { d ->
            val stem = path.substringAfterLast('/').substringBeforeLast('.')
            return "routines/${slug(d.title.ifEmpty { stem }, "mine")}.cue" to null
        }
        val o = lenient(body) ?: return null to (if (path.isNotEmpty()) "$path isn't JSON Boldly can read" else "A block isn't JSON Boldly can read") + (firstError(body)?.let { " ($it)" } ?: "")
        val keys = o.keys().asSequence().toSet()
        val stem = path.substringAfterLast('/').substringBeforeLast('.').takeIf { it.isNotEmpty() && it !in setOf("app", "answer", "boldly", "file") }.orEmpty()
        return when {
            "steps" in keys -> "routines/${slug(o.optString("title").ifEmpty { stem }, "mine")}.cue" to null
            "view" in keys -> "widgets/${slug(stem.ifEmpty { o.optString("title") }, "widget")}" to null
            keys.any { it in setOf("screens", "live", "rules", "values") } || path.endsWith("app.json") || path.endsWith("app.cue") ->
                if ("screens" !in keys && o.optString("title").isEmpty()) null to "This is part of an app (${keys.joinToString(", ")}), but it has no name and no screen, so it can't be an app on its own yet"
                else "apps/${slug(o.optString("title").ifEmpty { stem }, "new-app")}/app.cue" to null
            else -> {
                val fit = KEYS.map { (k, ks) -> Triple(k, keys.count { it in ks }, keys.all { it in ks }) }.filter { it.third && it.second > 0 }.sortedByDescending { it.second }
                if (fit.isNotEmpty() && (fit.size == 1 || fit[1].second < fit[0].second)) fit[0].first to null
                else null to "Boldly couldn't tell what ${if (path.isEmpty()) "a block" else path} is. It needs its path on the line above it, like apps/<name>/app.cue or routines/<name>.cue"
            }
        }
    }

    private fun firstError(t: String) = runCatching { JSONObject(t); null }.getOrElse { it.message?.substringBefore(" at character")?.take(80) }

    fun setup(dir: File): String {
        val names = buildList {
            // The .cue when both are there: that's the one Boldly uses.
            ORDER.filter { File(dir, it).exists() && !(it.endsWith(".json") && File(dir, it.removeSuffix(".json") + ".cue").exists()) }.forEach(::add)
            File(dir, "widgets").listFiles { f -> f.name.endsWith(".cue") || f.name.endsWith(".json") && !File(f.parentFile, f.name.removeSuffix(".json") + ".cue").exists() }?.sortedBy { it.name }?.forEach { add("widgets/${it.name}") }
            File(dir, "pages").listFiles { f -> f.name.endsWith(".cue") || f.name.endsWith(".json") && !File(f.parentFile, f.name.removeSuffix(".json") + ".cue").exists() }?.sortedBy { it.name }?.forEach { add("pages/${it.name}") }
        }
        val day = SimpleDateFormat("d MMMM yyyy", Locale.UK).format(Date())
        val head = """# My Boldly home

Shared from Boldly on $day. This one file holds every file in the Boldly
folder. To change the home screen, edit home.cue, dock.cue, theme.cue or
a widgets/ or pages/ file below (GUIDE.md explains them, apps.json lists the apps on
this phone) and give back this whole file, or only the files you changed.
Opened with Boldly on the phone, it shows what will change before anything
is applied.
"""
        return head + names.joinToString("") { n ->
            val text = File(dir, n).readText().trimEnd('\n')
            "\n<!-- boldly:file $n -->\n````${when { n.endsWith(".json") -> "json"; n.endsWith(".cue") -> "cue"; else -> "markdown" }}\n$text\n````\n"
        }
    }

    // Keys of the result: "home", "dock", "theme" or "widgets/<name>".
    fun read(name: String, text: String): Read {
        val blocks = sections(text)
        if (blocks.isNotEmpty()) return pick(blocks)
        val base = name.substringAfterLast('/')
        FILE.find(base)?.let { return Read(mapOf(it.groupValues[1].lowercase() to text), emptyList()) }
        // A shared answer may be a bare file body or one ```json block in prose.
        val bare = Regex("```(?:json)?\\s*\\n([\\s\\S]*?)\\n```").find(text)?.groupValues?.get(1)
        val raw = runCatching { Cue.parse(text) }.getOrNull() ?: bare?.let { b -> runCatching { Cue.parse(b) }.getOrNull() } ?: return nothing("${base.ifEmpty { "This file" }} isn't a Boldly file")
        val body = if (runCatching { JSONObject(text) }.isSuccess) text else raw.toString(2)
        val keys = raw.keys().asSequence().toList()
        if (keys.isNotEmpty() && keys.all { k -> k.removeSuffix(".json") in KEYS && raw.opt(k) is JSONObject }) {
            return Read(keys.associate { it.removeSuffix(".json") to raw.getJSONObject(it).toString(2) }, emptyList())
        }
        if (raw.has("view")) return Read(mapOf("widgets/${base.removeSuffix(".json").ifEmpty { "widget" }}" to body), emptyList())
        val fit = KEYS.map { (n, ks) -> Triple(n, keys.count { it in ks }, keys.all { it in ks }) }.filter { it.third && it.second > 0 }.sortedByDescending { it.second }
        if (fit.isEmpty() || (fit.size > 1 && fit[1].second == fit[0].second)) return nothing("Boldly couldn't tell which of its files this is. Name it home.json, dock.json, theme.json or menu.json")
        return Read(mapOf(fit[0].first to body), emptyList())
    }

    private fun sections(text: String, unnamed: Boolean = false): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val lines = text.split(Regex("\\r?\\n"))
        var name: String? = null
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val mark = MARK.find(line.trim())
            if (mark != null) { name = mark.groupValues[1]; i++; continue }
            val fence = FENCE.find(line)
            if (fence != null) NAMED.find(line)?.let { name = it.groupValues[1] }
            if (fence == null) { NAMED.find(line)?.let { name = it.groupValues[1] }; i++; continue }
            val close = Regex("^${fence.groupValues[1]}\\s*$")
            val body = ArrayList<String>()
            i++
            while (i < lines.size && !close.matches(lines[i])) body += lines[i++]
            (name ?: if (unnamed) "" else null)?.let { out += it to body.joinToString("\n") + "\n" }
            name = null
            i++
        }
        return out
    }

    private fun pick(blocks: List<Pair<String, String>>): Read {
        val files = LinkedHashMap<String, String>()
        val skipped = ArrayList<String>()
        for ((name, text) in blocks) {
            val own = FILE.find(name)
            val widget = WIDGET.find(name)
            when {
                MADE.matches(name) -> files[name] = text
                own != null -> files[own.groupValues[1].lowercase()] = text
                widget != null -> files["widgets/${widget.groupValues[1]}"] = text
                name !in OURS -> skipped += "$name isn't a file Boldly uses yet, so it was left out"
            }
        }
        if (files.isEmpty() && skipped.isEmpty()) skipped += "It holds no home.json, dock.json or theme.json to change"
        return Read(files, skipped)
    }

    private fun nothing(why: String) = Read(emptyMap(), listOf(why))

    // What applying `after` instead of `before` changes, in plain words.
    fun changes(name: String, before: JSONObject, after: JSONObject, store: AppStore): List<String> {
        if (name.startsWith("widgets/")) return listOf(if (before.length() == 0) "Adds the ${name.removePrefix("widgets/")} widget" else "Changes the ${name.removePrefix("widgets/")} widget")
        val out = ArrayList<String>()
        val keys = (before.keys().asSequence() + after.keys().asSequence()).toSet()
        for (k in keys) {
            val a = before.opt(k)
            val b = after.opt(k)
            if (a?.toString() == b?.toString()) continue
            out += say(name, k, a, b, store)
        }
        return out
    }

    private fun label(x: Any?, store: AppStore) = when (x) {
        is String -> store.resolve(x)?.label ?: x
        is JSONObject -> when {
            x.has("folder") -> "folder “${x.optString("folder")}”"
            x.has("widget") -> "widget “${x.optString("widget")}”"
            x.has("android") -> "an Android widget"
            x.has("label") -> "“${x.optString("label")}”"
            x.has("app") -> store.resolve(x.optString("app"))?.label ?: x.optString("app")
            x.has("do") -> DOES[x.optString("do")] ?: x.optString("do")
            x.has("files") -> "folder link ${x.optString("files")}"
            x.has("view") -> "app “${x.optString("view")}”"
            else -> "an item"
        }
        else -> x.toString()
    }

    val DOES = mapOf("open-file" to "Open a file", "recent-files" to "Recent files", "look" to "Look", "add-widget" to "Add widget",
        "undo" to "Undo last change", "share-setup" to "Share my setup", "apply-setup" to "Apply a setup file", "edit-menu" to "Edit this menu")

    private fun say(name: String, key: String, a: Any?, b: Any?, store: AppStore): List<String> {
        if (name == "menu" && key == "apps") return if (((a as? JSONObject)?.length() ?: 0) == 0 && ((b as? JSONObject)?.length() ?: 0) == 0) emptyList() else listOf("Hold menus of apps: changed")
        if (name == "menu" && key == "dev") return listOf("Testing tools in the menu: ${if (b == true) "shown" else "hidden"}")
        val where = when (name) { "dock" -> "Dock"; "menu" -> "Hold menu"; else -> "Home" }
        if (key == "apps" || key == "items") return listed("$where apps", a as? JSONArray, b as? JSONArray) { label(it, store) }
        if (key == "cards") return listed("Cards", a as? JSONArray, b as? JSONArray) { c -> (c as? JSONObject)?.let { "“${it.optString("title").ifEmpty { it.optString("text").take(40) }}”" } ?: "a card" }
        if (key == "clock" && b is JSONObject) {
            val o = a as? JSONObject ?: JSONObject()
            return buildList {
                if (o.optBoolean("show", true) != b.optBoolean("show", true)) add(if (b.optBoolean("show", true)) "Clock: shown" else "Clock: hidden")
                if (o.optInt("hours", 24) != b.optInt("hours", 24)) add("Clock: ${b.optInt("hours", 24)}-hour")
            }
        }
        if (key == "motion" && b is JSONObject) {
            val o = a as? JSONObject ?: JSONObject()
            val whenText = mapOf("install" to "on first start", "morning" to "each morning", "unlock" to "on unlock")
            return b.keys().asSequence().filter { o.optString(it) != b.optString(it) }.map { "Motion ${whenText[it] ?: it}: ${o.optString(it, "-")} → ${b.optString(it)}" }.toList()
        }
        if (key == "pages") {
            val o = a as? JSONObject ?: JSONObject()
            val n = b as? JSONObject ?: JSONObject()
            val side = mapOf("left" to "to the left", "right" to "to the right")
            return (o.keys().asSequence() + n.keys().asSequence()).toSet().mapNotNull { s ->
                val was = o.optJSONArray(s)?.list().orEmpty().map { it.toString() }
                val now = n.optJSONArray(s)?.list().orEmpty().map { it.toString() }
                val added = now - was.toSet(); val gone = was - now.toSet()
                when {
                    added.isNotEmpty() -> "Adds a page ${side[s] ?: s} of home: " + added.joinToString(", ") { pretty(it) }
                    gone.isNotEmpty() -> "Removes the page ${gone.joinToString(", ") { pretty(it) }}"
                    else -> null
                }
            }
        }
        if (key == "look") return listOf("Look: ${b ?: "as the phone is"}")
        if (key == "icons") return listOf("Icons: ${b}")
        if (key == "background" || key == "morning") return listOf((if (key == "morning") "Morning background: " else "Background: ") + pretty(b.toString()))
        val labels = mapOf("date" to "Date", "labels" to "Dock names", "drift" to "Background drift", "background" to "Background", "morning" to "Morning background", "paper" to "Paper colour", "ink" to "Ink colour", "accent" to "Accent colour")
        if (b is Boolean) return listOf("${labels[key] ?: key}: ${if (b) "on" else "off"}")
        return listOf("${labels[key] ?: key}: ${short(a)} → ${short(b)}")
    }

    // "lines/horizon-sea" -> "Horizon sea".
    private fun pretty(v: String) = v.substringAfterLast('/').replace('-', ' ').replaceFirstChar { it.uppercase() }

    private fun short(v: Any?) = (v ?: "-").toString().removePrefix("strands/")

    private fun listed(what: String, a: JSONArray?, b: JSONArray?, show: (Any?) -> String): List<String> {
        val before = a?.list().orEmpty()
        val after = b?.list().orEmpty()
        val had = before.map { it.toString() }.toSet()
        val has = after.map { it.toString() }.toSet()
        val added = after.filter { it.toString() !in had }.map(show)
        val removed = before.filter { it.toString() !in has }.map(show)
        return buildList {
            if (added.isNotEmpty()) add("$what: adds ${added.joinToString(", ")}")
            if (removed.isNotEmpty()) add("$what: removes ${removed.joinToString(", ")}")
            if (isEmpty()) add("$what: new order")
        }
    }
}
