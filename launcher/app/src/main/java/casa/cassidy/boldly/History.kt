package casa.cassidy.boldly

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Catch-up's last three days: what came in, kept so you can look back after
// it's cleared. Only on this phone, in Boldly's private files (not backed
// up, not in the Boldly folder that syncs, never sent). Older than three days
// goes by itself; codes are never kept; nothing for an app hidden from
// catch-up. No Android here, so test/catchup checks it on a desktop JVM.
class Seen(val id: String, val pkg: String, val app: String, val who: String, val text: String, val at: Long, val call: Boolean = false) {
    fun json(): JSONObject = JSONObject().put("id", id).put("pkg", pkg).put("app", app).put("who", who).put("text", text).put("at", at)
        .apply { if (call) put("call", true) }

    companion object {
        fun of(o: JSONObject) = Seen(o.optString("id"), o.optString("pkg"), o.optString("app"), o.optString("who"), o.optString("text"), o.optLong("at"), o.optBoolean("call"))
    }
}

class History(private val file: File) {
    companion object {
        const val KEEP = 3 * 24 * 3_600_000L
        const val MOST = 600

        // What one notification leaves in the history, or null for nothing.
        fun entry(n: Note, hide: Set<String>): Seen? {
            if (n.pkg in hide || Catchup.noise(n) || Catchup.isCode(n)) return null
            val call = Catchup.isMissedCall(n)
            val text = when {
                call -> "Missed call"
                Catchup.isMail(n) -> listOf(n.title, n.text).filter { it.isNotBlank() }.joinToString(": ")
                else -> Catchup.lastText(n)
            }.let { Catchup.clip(it, 300) }
            if (text.isBlank()) return null
            val who = Catchup.who(n)
            // The same words from the same notification are one entry, however often it's posted again.
            val at = n.messages.lastOrNull()?.at?.takeIf { it > 0 } ?: n.postedAt
            return Seen(Integer.toHexString((n.pkg + "\u0000" + who + "\u0000" + text).hashCode()) + "-" + (at / 60_000).toString(36), n.pkg, n.app, who, text, at, call)
        }

        fun prune(list: List<Seen>, now: Long, hide: Set<String>) =
            list.filter { now - it.at < KEEP && it.at <= now + 60_000L && it.pkg !in hide }.sortedByDescending { it.at }.take(MOST)
    }

    @Synchronized
    fun read(now: Long = System.currentTimeMillis(), hide: Set<String> = emptySet()): List<Seen> {
        val all = runCatching { JSONArray(file.readText()) }.getOrNull() ?: return emptyList()
        return prune((0 until all.length()).map { Seen.of(all.getJSONObject(it)) }, now, hide)
    }

    @Synchronized
    fun add(entries: List<Seen>, now: Long = System.currentTimeMillis(), hide: Set<String> = emptySet()) {
        if (entries.isEmpty()) return
        val have = read(now, hide)
        val ids = have.mapTo(HashSet()) { it.id }
        val fresh = entries.filter { it.id !in ids }
        if (fresh.isEmpty()) return
        save(prune(have + fresh, now, hide))
    }

    @Synchronized
    fun forget(id: String, now: Long = System.currentTimeMillis()) = save(read(now).filter { it.id != id })

    @Synchronized
    fun forgetApp(pkg: String, now: Long = System.currentTimeMillis()) = save(read(now).filter { it.pkg != pkg })

    @Synchronized
    fun forgetAll() { file.delete() }

    private fun save(list: List<Seen>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        tmp.writeText(JSONArray(list.map { it.json() }).toString())
        tmp.renameTo(file)
    }
}
