package casa.cassidy.boldly

import org.json.JSONArray

// How an update from Play stands: none, available, downloading or ready.
data class PlayState(val state: String, val code: Int, val percent: Int)

// What the update card says: a newer Boldly is out, on its way, or here and
// waiting for a restart. Version is empty when Play doesn't name it.
data class Out(val kind: String, val version: String, val notes: String, val percent: Int)

// A release on GitHub: its version, what's new in a line, when it came out.
data class Release(val version: String, val notes: String, val at: Long)

// The rules behind Updates, with nothing of Android in them.
object UpdateRules {
    const val DAY = 24 * 60 * 60 * 1000L
    private val VERSION = Regex("^\\d+\\.\\d+\\.\\d+$")
    private val TAG = Regex("^boldly-(\\d+\\.\\d+\\.\\d+)$")
    private val LEAD = Regex("^[-*] \\*\\*(.+?)\\*\\*", RegexOption.MULTILINE)
    private const val PLAY = "com.android.vending"
    private val STORES = setOf("foundation.e.apps", "com.aurora.store")

    // A release build's x.y.z; a build that isn't one never offers updates.
    fun release(versionName: String?) = versionName?.takeIf { VERSION.matches(it) }

    // Where this copy came from, so where its updates do, by the app that
    // installed it: Play, a store that gets Play's copy, Obtainium, or GitHub.
    fun source(installer: String?) = when {
        installer == PLAY -> "play"
        installer in STORES -> "store"
        installer != null && installer.startsWith("dev.imranr.obtainium") -> "obtainium"
        else -> "github"
    }

    fun newer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    // The newest Boldly among GitHub's releases (Terminal's share the list).
    fun newest(releases: JSONArray): Release? = (0 until releases.length()).map { releases.getJSONObject(it) }
        .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
        .mapNotNull { r -> TAG.find(r.optString("tag_name"))?.let { Release(it.groupValues[1], notes(r.optString("body")), at(r.optString("published_at"))) } }
        .maxWithOrNull { a, b -> if (newer(a.version, b.version)) 1 else if (newer(b.version, a.version)) -1 else 0 }

    // What's new in one line: the bold lead words of the notes' first items.
    fun notes(body: String): String {
        val leads = LEAD.findAll(body).map { it.groupValues[1].trim().trimEnd('.') }.toList()
        if (leads.isEmpty()) return ""
        val line = leads.take(3).joinToString(", ")
        return line + if (leads.size > 3) " and more" else ""
    }

    private fun at(iso: String) = runCatching { java.time.Instant.parse(iso).toEpochMilli() }.getOrDefault(0L)

    // What's out for a copy not from Play. A store has Play's copy only
    // after Google looks at it, with no asking whether that's done: a day.
    fun out(build: String, latest: Release?, source: String, now: Long): Out? {
        if (latest == null || !newer(latest.version, build)) return null
        if (source == "store" && now - latest.at < DAY) return null
        return Out("out", latest.version, latest.notes, 0)
    }

    // What's out for a copy from Play, by Play's word.
    fun out(play: PlayState): Out? {
        if (play.state == "none") return null
        return Out(if (play.state == "available") "out" else play.state, "", "", play.percent)
    }

    // Put away (key: what was said, and of which version): that stays away,
    // and nothing else that's out is said for a day. Once it's downloading or
    // ready, that's new, and said.
    fun away(out: Out, key: String, dismissed: String?, at: Long, now: Long): Boolean {
        if (dismissed == null) return false
        if (dismissed == key) return true
        return out.kind == "out" && now - at < DAY
    }
}
