package casa.cassidy.boldly.link

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader

// Boldly's link to Claude, end to end on a desktop: a test relay
// (TinyRelay), the `anypath` machine played by machine.cjs with nostr-tools,
// and Boldly's own Courier and Relay with a launcher that only records.
// Made-up keys only. Exits 1 on any failure.
fun main() {
    val relay = TinyRelay()
    val node = ProcessBuilder("node", System.getenv("HERE") + "/machine.cjs", relay.url(), "6000").redirectErrorStream(true).start()
    val out = BufferedReader(InputStreamReader(node.inputStream))
    val invite = out.readLine()
    val peer = Courier.invite(invite) ?: error("invite not read: $invite")
    check(peer.name == "Claude" && peer.relays == listOf(relay.url())) { "invite fields" }
    check(Courier.invite("anypath://add?key=" + peer.key + "&inbox=https%3A%2F%2Fntfy.sh%2Fup1&name=x") == null) { "ntfy invites not taken yet" }
    check(Courier.invite("anypath://add?key=nothex&relay=wss%3A%2F%2Fa&name=x") == null) { "bad key refused" }
    check(Npub.short(peer.key).startsWith("npub1") && Npub.short(peer.key).length == 19) { "short key" }

    val secret = Schnorr.secret()
    val applied = ArrayList<String>()
    val home = object : Courier.Home {
        val block = Regex("<!-- boldly:file ([\\w/-]+)\\.json -->\\n`{3,}json\\n([\\s\\S]*?)\\n`{3,}")
        override fun files(text: String) = block.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }
        override fun apply(files: Map<String, String>) = files.mapValues { (name, text) ->
            applied += "$name=" + text.trim()
            if (name == "theme.json") "theme.json: \"paper\" is a colour like \"#1F6CC4\"" else null
        }
        override fun setup() = "# My Boldly home"
        override fun status() = JSONObject().put("applied", applied.size).toString(2)
    }
    val kept = HashMap<String, String>()
    val memory = object : Courier.Memory {
        override fun get(key: String) = kept[key]
        override fun put(key: String, value: String) { kept[key] = value }
    }
    val open = ArrayList<Relay>()
    val courier = Courier(secret, peer, home, memory, { e -> open.any { it.publish(e) } })
    check(peer.relays.any { Relay.publishOnce(it, Courier.hello(secret, peer, "Boldly test", System.currentTimeMillis() / 1000)) }) { "hello published" }
    for (url in peer.relays) open += Relay(url, Hex.of(Schnorr.publicKey(secret)), System.currentTimeMillis() / 1000 - Courier.OLDEST) { courier.take(it) }.also { it.start() }

    node.waitFor()
    val result = JSONObject(out.readLine())
    open.forEach { it.stop() }
    val replies = result.getJSONArray("replies")
    val texts = (0 until replies.length()).mapNotNull { replies.getJSONObject(it).optString("text", null) }
    var failed = 0
    fun expect(what: String, ok: Boolean) { if (!ok) { failed++; println("FAILED $what") } }
    expect("hello names its relays", replies.getJSONObject(0).getJSONObject("hello").getJSONObject("way").getJSONArray("relays").getString(0) == relay.url())
    expect("the phone key is ours", result.getString("phone") == Hex.of(Schnorr.publicKey(secret)))
    expect("files applied once (no replay, no stranger): $applied", applied == listOf("dock.json={ \"labels\": false }", "theme.json={ \"paper\": \"pink\" }"))
    expect("answer says what was used: $texts", texts.any { it.contains("dock.json: used.") && it.contains("theme.json: not used.") && it.contains("<!-- boldly:file status.json -->") })
    expect("status answered", texts.count { it.contains("status.json") } == 2)
    expect("two answers only", texts.size == 2)
    expect("split keeps parts small", Courier.split("a\n".repeat(20_000)).all { it.length <= Courier.PART })
    if (failed > 0) texts.forEach { println("--- " + it.take(300)) }
    println(if (failed == 0) "link end to end: all passed" else "$failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
