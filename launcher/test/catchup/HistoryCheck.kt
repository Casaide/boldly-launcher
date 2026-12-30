package casa.cassidy.boldly

import java.io.File

private var bad = 0
private fun ok(what: String, yes: Boolean) { if (!yes) { bad++; println("FAIL $what") } else println("ok   $what") }

fun main() {
    val now = 1_800_000_000_000L
    val hour = 3_600_000L
    val file = File.createTempFile("history", ".json").apply { delete(); deleteOnExit() }
    val h = History(file)
    val maria = Note("w1", "com.whatsapp", "WhatsApp", "msg", "Maria", "Lunch at 1?", messages = listOf(Message("Maria", "Lunch at 1?", now - hour)), postedAt = now - hour)
    val code = Note("c1", "com.bank", "Bank", "", "Bank", "Your code is 123456", postedAt = now)
    val song = Note("s1", "com.spotify.music", "Spotify", "transport", "Song", "Artist", postedAt = now)
    val call = Note("d1", "com.google.android.dialer", "Phone", "call", "Missed call", "Mum", postedAt = now - 2 * hour)
    val old = Note("o1", "org.thoughtcrime.securesms", "Signal", "msg", "Teo", "See you", postedAt = now - 4 * 24 * hour)
    val hidden = Note("x1", "com.strava", "Strava", "social", "Strava", "Kudos", postedAt = now)
    val hide = setOf("com.strava")
    h.add(listOfNotNull(maria, code, song, call, old, hidden).mapNotNull { History.entry(it, hide) }, now, hide)
    val list = h.read(now, hide)
    ok("keeps Maria and the missed call, newest first: ${list.map { it.who }}", list.map { it.who } == listOf("Maria", "Mum"))
    ok("never keeps codes or media", list.none { it.pkg == "com.bank" || it.pkg == "com.spotify.music" })
    ok("missed call reads as one", list[1].text == "Missed call" && list[1].call)
    // The same message posted again is one entry.
    h.add(listOfNotNull(History.entry(maria, hide)), now, hide)
    ok("same message once", h.read(now, hide).size == 2)
    // Three days later it has gone by itself.
    ok("older than three days goes", h.read(now + 3 * 24 * hour, hide).isEmpty())
    // Hiding an app later drops what was kept for it.
    ok("hidden app drops out", h.read(now, setOf("com.whatsapp")).map { it.who } == listOf("Mum"))
    h.forget(list[0].id, now)
    ok("forget one", h.read(now, hide).map { it.who } == listOf("Mum"))
    h.forgetAll()
    ok("forget all", h.read(now, hide).isEmpty() && !file.exists())
    if (bad > 0) { println("$bad failed"); kotlin.system.exitProcess(1) }
    println("all passed")
}
