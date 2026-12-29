package casa.cassidy.boldly.link

import org.json.JSONArray
import org.json.JSONObject

// What a link to Claude does with a message, apart from Android: plain JVM,
// checked on a desktop (boldly/test/link).
// - Only the paired key gets through: a gift wrap opens only for us, and its
//   seal only says who wrote if that key signed it. Everyone else is dropped
//   with nothing said, as ekho does.
// - Each message is taken once (ids remembered), none dated more than three
//   days back or a day ahead, and per file never one older than the one
//   applied: a relay sending an old one again changes nothing.
// - A message holding Boldly files (the same blocks as Share my setup) is
//   applied through the launcher's own checks, each with its Undo, and the
//   answer says what was used and carries status.json. "setup" or "status"
//   gets the whole folder or the status back.
internal class Courier(
    private val secret: ByteArray,
    val peer: Peer,
    private val home: Home,
    private val memory: Memory,
    private val send: (Event) -> Boolean,
    private val now: () -> Long = { System.currentTimeMillis() / 1000 },
) {
    // The other end: anypath's machine, as its link named it.
    class Peer(val key: String, val name: String, val relays: List<String>) {
        fun json(): JSONObject = JSONObject().put("key", key).put("name", name).put("relays", JSONArray(relays))

        companion object {
            fun from(o: JSONObject) = Peer(o.getString("key"), o.getString("name"), (0 until o.getJSONArray("relays").length()).map { o.getJSONArray("relays").getString(it) })
        }
    }

    // The launcher, as the courier sees it.
    interface Home {
        // Keys "home", "dock", "theme", "widgets/<n>" -> text, from a message.
        fun files(text: String): Map<String, String>
        // Names "home.json" etc. -> text, checked and applied together with one
        // Undo. Each name's problem, or null when it was used.
        fun apply(files: Map<String, String>): Map<String, String?>
        fun setup(): String
        fun status(): String
    }

    interface Memory {
        fun get(key: String): String?
        fun put(key: String, value: String)
    }

    private val seen = LinkedHashSet<String>().apply {
        memory.get("seen")?.let { JSONArray(it) }?.let { a -> for (i in 0 until a.length()) add(a.getString(i)) }
    }

    // A gift wrap from a relay. True when it was ours to take and was taken.
    @Synchronized
    fun take(wrap: JSONObject): Boolean {
        val note = Gift.open(secret, wrap) ?: return false
        if (note.from != peer.key || note.id in seen) return false
        val t = now()
        if (note.at < t - OLDEST || note.at > t + AHEAD) return false
        remember(note.id)
        if (note.kind == Gift.CHAT) answer(note)
        return true
    }

    private fun answer(note: Gift.Note) {
        val files = home.files(note.content)
        if (files.isEmpty()) {
            when (note.content.trim().lowercase()) {
                "setup" -> reply(home.setup())
                "status" -> reply(statusBlock())
                else -> reply(HELP)
            }
            return
        }
        val lines = ArrayList<String>()
        val fresh = LinkedHashMap<String, String>()
        files.forEach { (key, text) ->
            val last = memory.get("at/$key")?.toLong() ?: 0
            if (note.at < last) lines += "$key.json: not applied, it is older than the one in use."
            else fresh["$key.json"] = text
        }
        val result = if (fresh.isEmpty()) emptyMap() else home.apply(fresh)
        result.forEach { (name, problem) ->
            if (problem == null) memory.put("at/" + name.removeSuffix(".json"), note.at.toString())
            lines += problem?.let { "$name: not used. $it" } ?: "$name: used."
        }
        reply(lines.joinToString("\n") + "\n\n" + statusBlock())
    }

    private fun statusBlock() = "<!-- boldly:file status.json -->\n````json\n${home.status().trimEnd()}\n````"

    // Said back to the peer, in parts that fit the `anypath` command's 16,000.
    fun reply(text: String): Boolean {
        val parts = split(text)
        return parts.withIndex().all { (i, part) ->
            val body = if (parts.size == 1) part else "(${i + 1}/${parts.size})\n$part"
            send(Gift.chat(secret, peer.key, body, now()))
        }
    }

    private fun remember(id: String) {
        seen += id
        while (seen.size > KEEP) seen.remove(seen.first())
        memory.put("seen", JSONArray(seen.toList()).toString())
    }

    companion object {
        const val OLDEST = 3 * 86_400L
        const val AHEAD = 86_400L
        const val KEEP = 500
        const val PART = 15_000
        val HELP = """Boldly takes its files here: each under a line <!-- boldly:file home.json --> (or dock.json, theme.json, widgets/<name>.json) in a ```json block, as in a shared setup. Send "setup" for every file, or "status" for status.json."""

        fun split(text: String): List<String> {
            if (text.length <= PART) return listOf(text)
            val out = ArrayList<String>()
            var rest = text
            while (rest.length > PART) {
                val cut = rest.lastIndexOf('\n', PART).takeIf { it > PART / 2 } ?: PART
                out += rest.substring(0, cut)
                rest = rest.substring(cut).trimStart('\n')
            }
            if (rest.isNotEmpty()) out += rest
            return out
        }

        // anypath://add?key=…&relay=…&name=…, as a machine shows it. Null if
        // it isn't one, or is for ntfy (not taken yet: link over Nostr).
        fun invite(text: String): Peer? {
            val scheme = "anypath://add?"
            val s = text.trim()
            if (!s.startsWith(scheme) || s.length > 1500) return null
            var key: String? = null
            var name = ""
            val relays = ArrayList<String>()
            for (part in s.removePrefix(scheme).split('&')) {
                val i = part.indexOf('=')
                if (i < 0) return null
                val v = runCatching { java.net.URLDecoder.decode(part.substring(i + 1), "UTF-8") }.getOrNull() ?: return null
                when (part.substring(0, i)) {
                    "key" -> key = v
                    "relay" -> relays += v
                    "name" -> name = v.take(40).filter { it >= ' ' }
                    "inbox" -> return null
                }
            }
            if (key == null || !Hex.HEX64.matcher(key).matches()) return null
            if (relays.isEmpty() || relays.size > 5 || !relays.all { it.matches(Regex("^wss?://[^/\\s]+.*")) && it.length <= 500 }) return null
            return Peer(key, name, relays)
        }

        // What tells the machine where to write: anypath's hello, sealed as data.
        fun hello(secret: ByteArray, peer: Peer, ourName: String, now: Long): Event =
            Gift.data(secret, peer.key, "anypath/hello",
                JSONObject().put("name", ourName).put("way", JSONObject().put("relays", JSONArray(peer.relays))).toString(), now)
    }
}
