package casa.cassidy.boldly

import android.content.ClipboardManager
import android.content.Intent
import java.io.File

// Making something with the person's agent app: they say what they want,
// Boldly hands the agent the guide, the capabilities and any file to
// change, and the agent answers with whole files in fenced blocks, each
// naming its path. The answer comes back by Share (Open with Boldly) or,
// when they copied it, by "Use what you copied", which reads the clipboard
// only when tapped. Either way it's checked and shown before Try; nothing
// runs by itself.
class Maker(private val act: HomeActivity) {
    private val prefs get() = act.getSharedPreferences("boldly-maker", 0)

    fun ask(start: String = "", extra: String = "") = act.ask.ask(
        "Make something with ${act.agentName()}",
        "${act.agentName().replaceFirstChar { it.uppercase() }} gets Boldly's guide and what this phone can do. Share its answer back to Boldly, or copy it and come back.",
        "What should it make?",
        listOf("A switch for the torch", "Quiet the phone when the battery is low", "A screen with my battery and Wi-Fi"),
        "Ask ${act.agentName()}", start) { send(it, extra) }

    // What goes to the agent stays small: the visible message is the
    // person's words and one line; a short guide goes as an attached file
    // (under LIMIT), with only the capabilities and the example that fit
    // what they asked, by plain word matching, and the rest as names. An
    // agent that can't take a file gets the short guide in the text.
    fun send(words: String, extra: String = "") {
        val core = runCatching { act.assets.open("boldly/CORE.md").use { it.readBytes().decodeToString() } }.getOrDefault("")
        val want = terms(words + " " + extra)
        val verbs = act.engine.verbs
        val fit = verbs.map { v -> v to want.count { w -> terms("${v.name} ${v.title} ${v.summary} ${v.noun}").any { it.startsWith(w) || w.startsWith(it) } } }
            .filter { it.second > 0 }.sortedByDescending { it.second }.take(12).map { it.first }
        val detail = fit.joinToString("\n") { v -> "- ${v.name} (${v.tier}): ${v.summary}" + (if (v.params.isNotEmpty()) ". " + v.params.entries.joinToString(", ") { "${it.key} ${it.value}" } else "") +
            (if (v.fields.isNotEmpty()) ". Gives " + v.fields.entries.joinToString(", ") { (k, f) -> "$k (${f.optString("kind")}${f.optString("unit").let { u -> if (u.isNotEmpty()) " $u" else "" }})" } else "") }
        val names = verbs.filter { it !in fit }.groupBy { it.entity }.entries.joinToString("\n") { (e, vs) -> "$e: " + vs.joinToString(" ") { it.name.substringAfter('.') } }
        val example = runCatching {
            act.assets.list("boldly/examples").orEmpty().filter { it.endsWith(".cue") }
                .map { n -> n to act.assets.open("boldly/examples/$n").use { it.readBytes().decodeToString() } }
                .maxByOrNull { (_, t) -> want.count { w -> terms(t).any { it.startsWith(w) } } }?.second
        }.getOrNull()
        val file = buildString {
            append(core)
            append("\n## Verbs that fit\n").append(detail.ifEmpty { "(none matched; see the names below)" }).append("\n")
            if (example != null && example.length < 1500) append("\n## An example routine\n```\n").append(example.trim()).append("\n```\n")
            append("\n## Every other verb, by name (ask me for details)\n").append(names).append("\n")
            if (extra.isNotBlank()) append("\n## What I have so far\n").append(extra.trim()).append("\n")
        }.let { if (it.length > LIMIT) it.take(LIMIT) else it }
        val agent = act.agents.default()
        val takesFiles = agent != null && listOf("text/markdown", "*/*").any { m ->
            act.packageManager.resolveActivity(Intent(Intent.ACTION_SEND).setType(m).setPackage(agent.app), 0) != null
        }
        prefs.edit().putLong("asked", System.currentTimeMillis()).putLong("asked-ever", System.currentTimeMillis()).putInt("sent-bytes", file.length).apply()
        if (takesFiles) {
            val f = File(act.cacheDir, "share/boldly-guide.md"); f.parentFile?.mkdirs(); f.writeText(file)
            act.askAgent("$words\n\nFor my Boldly launcher: follow the attached boldly-guide.md and answer with whole files in fenced blocks, each with its path on the line before.", "Make something with ${act.agentName()}", attach = Shared.GUIDE)
        } else {
            act.askAgent("$words\n\n" + core + "\n## Verbs that fit\n" + detail + "\n", "Make something with ${act.agentName()}")
        }
    }

    // Lower-case words of three letters or more, without common endings.
    private fun terms(t: String) = t.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it !in STOP }.map { it.removeSuffix("ing").removeSuffix("s") }.toSet()

    companion object {
        const val LIMIT = 8000
        private val STOP = setOf("the", "and", "when", "make", "with", "for", "that", "this", "please", "can", "you", "want", "turn", "show", "get", "set", "put", "app", "screen", "something")
    }

    // Back from the agent within half an hour: offer what they copied.
    fun resumed() {
        val at = prefs.getLong("asked", 0)
        if (at == 0L || System.currentTimeMillis() - at > 30 * 60_000) return
        prefs.edit().putLong("asked", 0).apply()
        act.notice("Got ${act.agentName()}'s answer?", "Use what you copied" to { useCopied() })
    }

    val recent get() = System.currentTimeMillis() - prefs.getLong("asked-ever", 0) < 2 * 3600_000

    fun useCopied() {
        val clip = act.getSystemService(ClipboardManager::class.java).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(act)?.toString().orEmpty()
        if (text.isBlank()) { act.notice("Nothing copied yet. Copy ${act.agentName()}'s whole answer, then try again", null); return }
        act.startActivity(Intent(act, OpenActivity::class.java).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text))
    }
}
