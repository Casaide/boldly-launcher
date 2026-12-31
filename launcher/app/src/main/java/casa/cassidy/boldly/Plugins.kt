package casa.cassidy.boldly

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest

// Plugins: an app or a website turned into things Boldly can do, from one
// small folder, plugins/<name>/ in the Boldly folder (Boldly's own examples
// sit in assets/boldly/plugins). plugin.cue says what it reads and does and
// where from:
//
//   feed: a news feed (RSS or Atom), cut down to what the person wants;
//   site: a website, opened in a hidden web page where the person signed in
//         once, with the plugin's script answering each read and act.
//
// Each plugin is an Offer like an app's own capabilities, so it is off until
// the person turns it on after seeing every verb and every site it reaches,
// and a change to its files turns it off again (the hash is in the seal).
class Plugins(private val context: Context) {
    class Plugin(val name: String, val m: JSONObject, val script: String, val from: String) {
        val title get() = m.optString("title", name)
        val site get() = m.optString("site")
        // Every host it may reach: its site, its feeds, and any it lists in hosts.
        val reaches: List<String> get() = (listOf(site) + feeds().flatMap { it.second } + list(m.optJSONArray("hosts")))
            .filter { it.isNotEmpty() }.mapNotNull { runCatching { URL(if ("://" in it) it else "https://$it").host }.getOrNull() }.distinct()
        fun feeds() = (m.optJSONObject("reads")?.let { r -> r.keys().asSequence().map { k -> k to list(r.optJSONObject(k)?.optJSONArray("feed")) }.toList() }).orEmpty()
    }

    val dir get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "boldly/plugins")
    @Volatile var all: List<Plugin> = emptyList()
        private set
    val sites by lazy { Sites(context) }

    // Every plugin as an Offer; one the person's folder has wins over Boldly's example of that name.
    fun find(): List<Offers.Offer> {
        val mine = dir.listFiles { f -> f.isDirectory }.orEmpty().sortedBy { it.name }.mapNotNull { d ->
            val cue = File(d, "plugin.cue").takeIf { it.exists() } ?: return@mapNotNull null
            read(d.name, "your Boldly folder", { cue.readText() }) { n -> File(d, n).takeIf { it.exists() && it.length() < 256_000 }?.readText() }
        }
        val examples = runCatching { context.assets.list("boldly/plugins") }.getOrNull().orEmpty().sorted().filter { n -> mine.none { it.first.name == n } }.mapNotNull { n ->
            read(n, "Boldly's examples", { context.assets.open("boldly/plugins/$n/plugin.cue").bufferedReader().readText() }) { f -> runCatching { context.assets.open("boldly/plugins/$n/$f").bufferedReader().readText() }.getOrNull() }
        }
        val both = mine + examples
        all = both.mapNotNull { it.first.takeIf { _ -> it.second.isEmpty() } }
        return both.map { (p, problem) -> offer(p, problem) }
    }

    // A plugin and what's wrong with it ("" if nothing).
    private fun read(name: String, from: String, cue: () -> String, file: (String) -> String?): Pair<Plugin, String> {
        val m = runCatching { Cue.loose(cue()) }.getOrElse { return Plugin(name, JSONObject(), "", from) to "plugin.cue doesn't read (${it.message})" }
        val scriptName = m.optString("script")
        val script = if (scriptName.isEmpty()) "" else file(scriptName) ?: return Plugin(name, m, "", from) to "its script $scriptName is missing"
        val p = Plugin(name, m, script, from)
        val problem = when {
            p.site.isNotEmpty() && !p.site.startsWith("https://") -> "its site must start with https://"
            p.site.isNotEmpty() && script.isEmpty() -> "a site plugin needs a script"
            p.feeds().any { (_, fs) -> fs.isEmpty() && p.site.isEmpty() } -> "a read needs a feed, or the plugin a site"
            p.feeds().flatMap { it.second }.any { !it.startsWith("https://") } -> "feeds must start with https://"
            verbs(p).length() == 0 -> "it reads and does nothing"
            else -> ""
        }
        return p to problem
    }

    // {title, tier, params, glyph} for each of its reads and acts, the shape an app's manifest has.
    private fun verbs(p: Plugin): JSONObject {
        val out = JSONObject()
        listOf("reads" to "read", "acts" to "act").forEach { (key, tier) ->
            val vs = p.m.optJSONObject(key) ?: return@forEach
            vs.keys().forEach { k ->
                val v = vs.optJSONObject(k) ?: JSONObject()
                out.put(k, JSONObject().put("title", v.optString("title", k)).put("tier", tier).put("params", v.optJSONObject("params") ?: JSONObject())
                    .apply { if (v.optBoolean("confirm")) put("confirm", true) })
            }
        }
        return out
    }

    private fun offer(p: Plugin, problem: String): Offers.Offer {
        val vs = verbs(p)
        val glyphs = JSONObject().apply { vs.keys().forEach { k -> put(k, (p.m.optJSONObject("reads")?.optJSONObject(k) ?: p.m.optJSONObject("acts")?.optJSONObject(k))?.optString("glyph")?.ifEmpty { null } ?: if (p.site.isNotEmpty()) "net" else "list") } }
        val file = JSONObject().put("manifest", JSONObject().put("name", p.m.optString("name", p.name)).put("verbs", vs)).put("glyphs", glyphs)
            .put("from", p.from).put("reaches", JSONArray(p.reaches)).apply { if (p.site.isNotEmpty()) put("site", p.site) }
        val hash = MessageDigest.getInstance("SHA-256").digest((Cue.write(p.m) + "\u0000" + p.script).toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        return Offers.Offer(PKG, p.title, "", file, p.name, hash, problem)
    }

    // Calls back (on a worker thread) after a burst of changes to any plugin's files.
    private var watchers: List<android.os.FileObserver> = emptyList()
    private val later = java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
    private var pending: java.util.concurrent.ScheduledFuture<*>? = null
    fun watch(changed: () -> Unit) {
        dir.mkdirs()
        watchers.forEach { it.stopWatching() }
        val dirs = listOf(dir) + dir.listFiles { f -> f.isDirectory }.orEmpty()
        watchers = listOf(object : android.os.FileObserver(dirs, CLOSE_WRITE or MOVED_TO or MOVED_FROM or DELETE or CREATE) {
            override fun onEvent(event: Int, path: String?) {
                if (path != null && path.startsWith(".")) return
                synchronized(later) {
                    pending?.cancel(false)
                    pending = later.schedule({ watch(changed); changed() }, 400, java.util.concurrent.TimeUnit.MILLISECONDS)
                }
            }
        }.also { it.startWatching() })
    }

    fun byName(name: String) = all.firstOrNull { it.name == name }

    // One read or act, from a worker thread.
    fun run(o: Offers.Offer, verb: String, params: JSONObject): Any? {
        val p = byName(o.plugin) ?: throw Problem("The plugin ${o.label} is gone")
        val feeds = p.m.optJSONObject("reads")?.optJSONObject(verb)?.optJSONArray("feed")
        if (feeds != null && feeds.length() > 0) {
            val v = p.m.optJSONObject("reads")!!.optJSONObject(verb)!!
            var failed: Throwable? = null
            val stories = list(feeds).flatMap { url -> runCatching { Feeds.parse(Feeds.fetch(url), p.title) }.getOrElse { e -> failed = e; emptyList() } }
            // Every feed failed: say why in words, not the error's.
            failed?.takeIf { stories.isEmpty() }?.let { e ->
                throw Problem(when (e) {
                    is Problem -> "${p.title}: ${e.message}"
                    is java.io.IOException -> "Couldn't reach ${p.title}. Check the connection, then try again."
                    else -> "${p.title} sent something Boldly can't read as a feed."
                })
            }
            // Pictures only from hosts the person saw it reaches; a plugin may ask
            // for a bigger size by swapping part of the address (pictures: swap: [from, to]).
            val reach = p.reaches.toSet()
            val swap = list(p.m.optJSONObject("pictures")?.optJSONArray("swap")).takeIf { it.size == 2 }
            stories.forEach { s ->
                val img = s.optString("image")
                val host = runCatching { URL(img).host }.getOrNull()
                if (img.isEmpty()) return@forEach
                if (host == null || host !in reach) s.remove("image")
                else if (swap != null && swap[0].isNotEmpty()) s.put("image", img.replace(swap[0], swap[1]))
            }
            return JSONObject().put("items", Feeds.pick(stories, list(v.optJSONArray("only")), list(v.optJSONArray("skip")), v.optInt("max", 20)))
        }
        if (p.site.isNotEmpty()) return sites.call(p, verb, params)
        throw Problem("${p.title} doesn't say how to $verb")
    }

    companion object {
        // The package name plugins go by in Offers; no app has it.
        const val PKG = "boldly.plugin"
        private fun list(a: JSONArray?) = (0 until (a?.length() ?: 0)).mapNotNull { a!!.optString(it).ifEmpty { null } }
    }
}
