package casa.cassidy.boldly

import android.content.Context

// Built-in sets of capabilities a person can turn off or on, from What
// Boldly can do. Off means gone everywhere: not in the list (so not in Put
// together, Terminal, agents or capabilities.json), not runnable, and the
// example apps that need it hidden. Kept in prefs boldly-packs as id ->
// on/off; one never set uses its default.
class Packs(private val context: Context) {
    class Pack(val id: String, val title: String, val line: String, val colour: String, val apps: Set<String>, val startsOff: Boolean = false)

    private val prefs = context.getSharedPreferences("boldly-packs", Context.MODE_PRIVATE)

    val all = listOf(
        // Needs a Jellyfin server, which most people don't have.
        Pack("videos", "Videos", "Films and series from your Jellyfin server", "#E0603A", setOf("videos"), startsOff = true),
        Pack("maps", "Maps and directions", "Places, routes and searches nearby, through your map app", "#1F8FC4", emptySet()),
        Pack("codes", "Saved codes", "Cards, tickets and QR codes you scan and keep", "#3D6BE0", setOf("codes", "scanner")),
    )

    fun of(id: String) = all.first { it.id == id }

    // A pack that starts off is on anyway once its service is linked.
    fun on(id: String): Boolean = when {
        prefs.contains(id) -> prefs.getBoolean(id, true)
        !of(id).startsOff -> true
        else -> id == "videos" && Jellyfin.of(context).linked
    }

    fun set(id: String, on: Boolean) = prefs.edit().putBoolean(id, on).apply()

    fun appOff(app: String) = all.any { app in it.apps && !on(it.id) }

    // Once, before the folder is first filled: someone who had Boldly before
    // these could be turned off keeps every one of them on.
    fun settle(hadBoldly: Boolean) {
        if (prefs.contains("settled")) return
        prefs.edit().putBoolean("settled", true).apply { if (hadBoldly) all.filter { it.startsOff }.forEach { putBoolean(it.id, true) } }.apply()
    }
}
