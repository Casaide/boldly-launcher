package casa.cassidy.boldly.kit

import android.content.Context
import casa.cassidy.boldly.Problem
import casa.cassidy.boldly.Verb
import casa.cassidy.boldly.field
import org.json.JSONObject

// The phone's capabilities as Boldly verbs: its hardware (the phone
// plugin's manifests), Subroutine's standard parts, notices, net,
// person and calendar. Engine adds these after the launcher's own
// (Abilities.kt), so torch.* and battery.get stay the launcher's.
object Kit {
    @Volatile private var made: List<Verb>? = null

    fun verbs(context: Context): List<Verb> = made ?: synchronized(this) {
        made ?: run {
            val app = context.applicationContext
            val front = Front(app)
            (Hardware(app, front).verbs + Blocks(app).verbs + Calendar(app, front).verbs).map(::plain)
        }.also { made = it }
    }

    // Android's own exceptions become a plain sentence: a missing permission
    // says which one, anything else says the part is away right now.
    private fun plain(v: Verb) = Verb(v.name, v.title, v.tier, v.glyph, v.summary, v.params, v.risky, v.would,
        v.fields.ifEmpty { FIELDS[v.name].orEmpty() }, v.noun.ifEmpty { NOUNS[v.name] ?: NOUNS[v.name.substringBefore('.')].orEmpty() }) { p ->
        try { v.run(p) }
        catch (e: Problem) { throw e }
        catch (e: SecurityException) {
            val perm = Regex("android\\.permission\\.([A-Z_]+)").find(e.message ?: "")?.groupValues?.get(1)
            throw Problem(if (perm != null) "Boldly needs the ${perm.lowercase().replace('_', ' ')} permission for ${v.title.lowercase()}" else "Boldly isn't allowed to ${v.title.lowercase()} yet")
        }
        catch (e: InterruptedException) { throw Problem("Stopped") }
        catch (e: Exception) { throw Problem("${v.title} is away right now" + (e.message?.takeIf { it.length < 80 }?.let { " ($it)" } ?: "")) }
    }

    // What reads' answers mean (Put together offers checks on bool and
    // percent fields), and what each answer is about, for sentences.
    private val FIELDS: Map<String, Map<String, JSONObject>> = mapOf(
        "screen.get" to mapOf("screen.awake" to field("bool", "is kept awake", "may sleep")),
        "sound.get" to mapOf(
            "sound.media" to field("percent", name = "the media volume"),
            "sound.ring" to field("percent", name = "the ring volume"),
            "sound.alarm" to field("percent", name = "the alarm volume"),
        ),
        "wifi.link" to mapOf("link.rssi" to field("number", name = "the Wi-Fi signal", unit = "dBm"), "link.ssid" to field("text", name = "the Wi-Fi network")),
        "location.get" to mapOf("place.accuracy" to field("number", name = "how sure", unit = "m")),
        "notice.list" to mapOf("notices" to field("list", name = "notices")),
        "net.scan" to mapOf("hosts" to field("list", name = "machines here")),
        "event.list" to mapOf("events" to field("list", name = "events")),
    )
    private val NOUNS = mapOf(
        "wifi" to "the Wi-Fi", "bluetooth" to "Bluetooth", "radio" to "the radios nearby", "nfc" to "the tag",
        "speech" to "what was said", "location" to "where you are", "sensors" to "the sensors", "sound" to "the sound",
        "screen" to "the screen", "phone" to "this phone", "notice" to "your notices", "person" to "you",
        "net" to "the network", "net.ping" to "the machine", "event" to "your calendar", "time" to "the time",
        "list" to "the list", "num" to "the number", "rand" to "the pick", "text" to "the words", "map" to "the record",
    )
}
