package casa.cassidy.boldly

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject

// Memory as capabilities (memory.*), so the Memory app, routines, Terminal
// and agents all use the same few verbs. Memory.kt decides what's kept and
// finds it; Inbox.kt keeps it as notifications come in.
object Remember {
    const val DEFAULT_DAYS = 365

    fun day(at: Long, now: Long = System.currentTimeMillis()): String {
        val d = Brief.startOfDay(now)
        return when {
            at >= d -> "today " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(at)
            at >= d - Memory.DAY -> "yesterday"
            at >= d - 6 * Memory.DAY -> java.text.SimpleDateFormat("EEEE", java.util.Locale.getDefault()).format(at)
            now - at < 300 * Memory.DAY -> java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(at)
            else -> java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(at)
        }
    }

    // One kept message for an answer: who, when, the facts and the original words.
    fun json(k: Kept, now: Long = System.currentTimeMillis()): JSONObject = k.json().put("day", day(k.at, now))
        .put("line", k.facts.joinToString(" · ") { it.said }).put("mark", k.who.trim().take(1).uppercase())

    // Turns memory on for `days`, or off (0, which forgets everything), in catchup.cue.
    fun keep(context: Context, days: Int): String? {
        val f = Folder(context)
        val j = runCatching { f.catchup() }.getOrDefault(JSONObject())
        j.put("remember", days.coerceIn(0, Memory.MAX_DAYS))
        val problem = f.apply("catchup.cue", Cue.write(j, Cue.notes(runCatching { f.file("catchup").readText() }.getOrDefault(""))))
        if (problem == null && days <= 0) Inbox.memory(context).forgetAll()
        return problem
    }

    fun verbs(context: Context): List<Verb> = listOf(
        Verb("memory.find", "Remember", "read", "list",
            "Finds what someone said in a message you kept: \"what did the plumber say about the boiler\". Gives the original words (asks every time)",
            // Gives out whole messages, so like code.get it asks every time,
            // never Always. The Remember screen reads Memory directly.
            mapOf("words" to "string"), risky = true, fields = mapOf("says" to field("text")), noun = "what was said",
            would = { "Look for \"${it.optString("words")}\" in what you kept" }) { p ->
            val days = Inbox.remembers(context)
            if (days <= 0) throw Problem(OFF)
            val now = System.currentTimeMillis()
            val found = Memory.find(Inbox.memory(context).read(now, days, Inbox.hidden(context)), p.optString("words"))
            val first = found.firstOrNull()
            JSONObject().put("found", JSONArray(found.map { json(it, now) })).put("count", found.size)
                .put("says", if (first == null) "Nothing kept about that." else "${first.who}, ${day(first.at, now)}: \"${first.text}\"")
        },
        Verb("memory.list", "Kept", "read", "list",
            "What memory kept lately, newest first: who, when and the facts (a price, a time, a promise), not the whole message",
            mapOf("who" to "*\"\" | string"), fields = mapOf("count" to field("number", name = "kept messages")), noun = "what you kept") { p ->
            val days = Inbox.remembers(context)
            val now = System.currentTimeMillis()
            val who = p.optString("who").trim()
            val all = if (days > 0) Inbox.memory(context).read(now, days, Inbox.hidden(context)) else emptyList()
            val list = all.filter { who.isEmpty() || it.who.contains(who, ignoreCase = true) }.take(50)
            JSONObject().put("on", days > 0).put("days", days).put("count", all.size).put("kept", JSONArray(list.map { json(it, now).apply { remove("text") } }))
                .put("people", JSONArray(all.map { it.who }.distinct().take(12)))
        },
        Verb("memory.keep", "Keep memory", "act", "list",
            "Turns memory on for so many days (it keeps only messages that hold something), or off with 0, which forgets everything it kept",
            mapOf("days" to "int & >=0 & <=3650"),
            would = { if (it.optInt("days", DEFAULT_DAYS) <= 0) "Stop remembering and forget everything kept" else "Remember what matters for ${it.optInt("days", DEFAULT_DAYS)} days" }) { p ->
            val days = p.optInt("days", DEFAULT_DAYS)
            keep(context, days)?.let { throw Problem("Couldn't save catchup.cue: $it") }
            JSONObject().put("on", days > 0).put("days", days)
        },
        Verb("memory.forget", "Forget", "act", "list", "Forgets one kept message, or everything kept from one person",
            mapOf("id" to "*\"\" | string", "who" to "*\"\" | string"),
            would = { if (it.optString("who").isNotEmpty()) "Forget everything kept from ${it.optString("who")}" else "Forget that message" }) { p ->
            val m = Inbox.memory(context)
            when {
                p.optString("id").isNotEmpty() -> m.forget(p.optString("id"))
                p.optString("who").isNotEmpty() -> m.forgetWho(p.optString("who"))
                else -> throw Problem("Say which message (id) or whose (who)")
            }
            JSONObject().put("forgot", true)
        },
        Verb("memory.ask", "Ask memory", "act", "list", "Opens Remember, to ask what someone said (words fill the question)",
            mapOf("words" to "*\"\" | string"), would = { "Open Remember" }) { p ->
            context.startActivity(Intent(context, MemoryActivity::class.java).putExtra(MemoryActivity.WORDS, p.optString("words")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            JSONObject().put("opened", "remember")
        },
    )

    const val OFF = "Memory is off. Turn it on in the Remember app, or with memory.keep."
}
