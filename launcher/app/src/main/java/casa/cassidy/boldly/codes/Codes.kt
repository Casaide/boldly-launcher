package casa.cassidy.boldly.codes

import android.content.Context
import android.content.Intent
import casa.cassidy.boldly.Problem
import casa.cassidy.boldly.Verb
import casa.cassidy.boldly.field
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

// Saved codes: loyalty cards, tickets, Wi-Fi and any other QR code or
// barcode, kept to show again at a till or a gate. They are capabilities
// (code.*) so routines, Terminal, an agent and the Codes app made of files
// all use the same ones; Boldly's own screens only scan, save and show.
//
// Kept in Boldly's private storage, not the Boldly folder: a code can be a
// Wi-Fi password or a boarding pass, so it isn't synced or shared with the
// setup. Only code.get gives out what a code says, and it asks every time.
class Codes private constructor(private val context: Context) {
    companion object {
        @Volatile private var one: Codes? = null
        fun of(context: Context) = one ?: synchronized(this) { one ?: Codes(context.applicationContext).also { one = it } }
    }

    class Code(val id: String, val name: String, val text: String, val format: String, val colour: String, val added: Long, val used: Long) {
        fun json() = JSONObject().put("id", id).put("name", name).put("text", text).put("format", format)
            .put("colour", colour).put("added", added).put("used", used)

        // What a list shows: never the code itself.
        fun summary() = JSONObject().put("id", id).put("name", name).put("format", format).put("kind", Art.kind(format))
            .put("line", What.of(text).line).put("colour", colour.ifEmpty { Art.hue(name) }).put("mark", name.take(1).uppercase())
            .put("added", added).put("used", used)

        companion object {
            fun of(o: JSONObject) = Code(o.getString("id"), o.optString("name"), o.getString("text"), Art.name(o.optString("format", "QRCode")),
                o.optString("colour"), o.optLong("added"), o.optLong("used"))
        }
    }

    private val file get() = File(context.filesDir, "codes.json")
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    fun onChange(f: () -> Unit) { listeners += f }

    @Synchronized fun all(): List<Code> = runCatching {
        val a = JSONArray(file.readText())
        (0 until a.length()).map { Code.of(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    @Synchronized private fun keep(list: List<Code>) {
        val tmp = File(file.path + ".new")
        tmp.writeText(JSONArray(list.map { it.json() }).toString())
        tmp.renameTo(file)
        listeners.forEach { runCatching { it() } }
    }

    // Most used first, then newest: the card you show every week stays on top.
    fun sorted() = all().sortedWith(compareByDescending<Code> { it.used }.thenByDescending { it.added })

    // By id, then by name: the exact name, else the one name that has these words.
    fun find(key: String): Code? {
        val k = key.trim()
        if (k.isEmpty()) return null
        val list = all()
        list.firstOrNull { it.id == k }?.let { return it }
        list.firstOrNull { it.name.equals(k, ignoreCase = true) }?.let { return it }
        val words = Names.tidy(k).lowercase().removeSuffix(" card").trim()
        return list.filter { it.name.lowercase().contains(words) }.singleOrNull()
    }

    private fun need(p: JSONObject): Code {
        val key = p.optString("code")
        if (key.isEmpty()) throw Problem("Which code?")
        return find(key) ?: throw Problem(if (all().isEmpty()) "No codes saved yet" else "No saved code called $key")
    }

    // Never saves a code without what it says and a name. The same code saved
    // again keeps one copy, with the newer name.
    @Synchronized fun save(text: String, format: String, name: String, colour: String = ""): Code {
        val n = Names.tidy(name)
        if (text.isEmpty()) throw Problem("There's no code to save")
        if (n.isEmpty()) throw Problem("What should it be called?")
        if (!Art.drawable(text, format)) throw Problem("That can't be a ${Art.kind(format)}")
        val list = all()
        val same = list.firstOrNull { it.text == text && it.format == format }
        val c = Code(same?.id ?: UUID.randomUUID().toString().take(8), n, text, format, colour.ifEmpty { same?.colour ?: "" },
            same?.added ?: System.currentTimeMillis(), same?.used ?: 0)
        keep(list.filter { it.id != c.id } + c)
        return c
    }

    @Synchronized fun rename(id: String, name: String): Code {
        val n = Names.tidy(name)
        if (n.isEmpty()) throw Problem("What should it be called?")
        val list = all()
        val c = list.firstOrNull { it.id == id } ?: throw Problem("That code is gone")
        val r = Code(c.id, n, c.text, c.format, c.colour, c.added, c.used)
        keep(list.map { if (it.id == id) r else it })
        return r
    }

    @Synchronized fun remove(id: String): Code {
        val list = all()
        val c = list.firstOrNull { it.id == id } ?: throw Problem("That code is gone")
        keep(list.filter { it.id != id })
        return c
    }

    @Synchronized fun shown(id: String) {
        val list = all()
        if (list.none { it.id == id }) return
        keep(list.map { if (it.id == id) Code(it.id, it.name, it.text, it.format, it.colour, it.added, System.currentTimeMillis()) else it })
    }

    private fun open(i: Intent) = context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    val verbs: List<Verb> = listOf(
        Verb("code.list", "Saved codes", "read", "qr", "Your saved cards, tickets and QR codes, most used first (names and kinds, not what they say)",
            fields = mapOf("codes" to field("list", name = "saved codes")), noun = "your saved codes") {
            JSONObject().put("codes", JSONArray(sorted().map { it.summary() })).put("count", all().size)
        },
        // What a code says can be a Wi-Fi password or a boarding pass, so
        // giving it out asks every time, like sending: never an Always.
        Verb("code.get", "A saved code", "read", "qr", "One saved code: its name, its kind and what it says (asks every time)",
            mapOf("code" to "string"), risky = true, would = { "Give out what ${find(it.optString("code"))?.name ?: it.optString("code")} says" },
            fields = mapOf("name" to field("text")), noun = "the code") { p ->
            val c = need(p)
            val w = What.of(c.text)
            c.json().put("kind", Art.kind(c.format)).put("what", w.kind).put("line", w.line).apply { w.link?.let { put("link", it) } }
        },
        Verb("code.show", "Show a code", "act", "qr", "Shows a saved code full screen and bright, for a till or a gate",
            mapOf("code" to "string"), would = { "Show ${find(it.optString("code"))?.name ?: it.optString("code")}" }) { p ->
            val c = need(p)
            open(Intent(context, CodeActivity::class.java).putExtra(CodeActivity.SHOW, c.id))
            JSONObject().put("shown", c.name)
        },
        Verb("code.scan", "Scan a code", "act", "qr", "Opens the camera to read a card, ticket or QR code, then asks what to call it",
            would = { "Scan a code to save" }) {
            open(Intent(context, ScanActivity::class.java))
            JSONObject().put("opened", "camera")
        },
        Verb("code.pick", "Code from a picture", "act", "qr", "Reads the code on a screenshot or photo you pick, then asks what to call it",
            would = { "Read a code from a picture" }) {
            open(Intent(context, CodeActivity::class.java).putExtra(CodeActivity.PICK, true))
            JSONObject().put("opened", "pictures")
        },
        Verb("code.save", "Save a code", "act", "qr", "Saves a code from its text (a card number, a link), to show later",
            mapOf("text" to "string", "name" to "string", "format" to "string | *\"QRCode\"", "colour" to "string | *\"\""),
            would = { "Save ${it.optString("name")}" }) { p ->
            save(p.optString("text"), Art.name(p.optString("format").ifEmpty { "QRCode" }), p.optString("name"), p.optString("colour")).summary()
        },
        Verb("code.rename", "Rename a code", "act", "qr", "Gives a saved code a new name",
            mapOf("code" to "string", "name" to "string"), would = { "Rename ${it.optString("code")} to ${it.optString("name")}" }) { p ->
            rename(need(p).id, p.optString("name")).summary()
        },
        Verb("code.remove", "Delete a code", "act", "qr", "Deletes a saved code", mapOf("code" to "string"), risky = true,
            would = { "Delete ${find(it.optString("code"))?.name ?: it.optString("code")}" }) { p ->
            JSONObject().put("removed", remove(need(p).id).name)
        },
    )
}
