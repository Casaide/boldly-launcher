package casa.cassidy.boldly

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// Messages an app hands Boldly through its capabilities: <app>.message.since
// gives them, <app>.message.read marks them read in the app (and clears its
// notification). Catch-up shows them as their own cards, with a title, a
// picture, how urgent, a link and Mark read. While an app answers, its own
// notifications stay out of catch-up, so nothing shows twice.
//
// Nothing here asks the person in the background: message.since runs only
// once they've said Always to it, from the card that offers it.
object AppMessages {
    class Msg(val app: String, val pkg: String, val label: String, val id: String, val from: String, val title: String,
              val text: String, val at: Long, val level: String, val picture: String, val link: String, val via: String) {
        val key get() = "$app/$id"
    }

    @Volatile var shown: List<Msg> = emptyList()
        private set
    // Apps whose message.since answered last time.
    @Volatile var answering: Set<String> = emptySet()
        private set
    private val watched = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    // Apps that are on and give messages.
    fun sources(engine: Engine): List<Offers.Offer> = engine.offers.found.filter { engine.offers.on(it) && it.verbs.has("message.since") }

    // Ones the person hasn't said Always to yet: catch-up offers each once.
    fun waiting(engine: Engine) = sources(engine).filter { !engine.allowedNow("${it.name}.message.since") }

    // Reads every source again; worker thread. changed: an app said
    // something came or was read.
    fun fetch(context: Context, changed: () -> Unit): List<Msg> {
        val engine = Engine.of(context)
        val out = ArrayList<Msg>()
        val ok = HashSet<String>()
        sources(engine).forEach { o ->
            if (watched.add(o.key)) listOf("message.arrived", "message.read").forEach { e -> engine.offers.listen(o, e, changed) }
            val r = engine.run("${o.name}.message.since", JSONObject().put("limit", 30), "catch-up")
            val list = (r.value as? JSONObject)?.optJSONArray("messages") ?: return@forEach
            ok += o.pkg
            out += read(o, list)
        }
        answering = ok
        shown = out.sortedByDescending { it.at }
        return shown
    }

    // Only the ones still unread in the app.
    fun read(o: Offers.Offer, list: JSONArray): List<Msg> = (0 until list.length()).mapNotNull { list.optJSONObject(it) }
        .filter { !it.optBoolean("read") && it.optString("id").isNotEmpty() }
        .map { m ->
            Msg(o.name, o.pkg, o.label, m.optString("id"), m.optString("from"), m.optString("title").takeIf { it != "null" }.orEmpty(),
                m.optString("text"), m.optLong("at"), m.optString("level", "usual"), safe(m.optString("picture")), safe(m.optString("link")), m.optString("via"))
        }

    // Only https addresses are shown or opened.
    private fun safe(u: String) = if (Regex("^https://[^\\s]+$").matches(u)) u else ""

    // Mark read, from its card: the person's own tap; worker thread.
    fun markRead(context: Context, m: Msg): Engine.Result {
        val r = Engine.of(context).run("${m.app}.message.read", JSONObject().put("id", m.id), "Mark read in catch-up")
        if (r.ok) shown = shown.filter { it.key != m.key }
        return r
    }
}
