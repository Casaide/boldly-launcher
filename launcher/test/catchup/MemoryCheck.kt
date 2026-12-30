package casa.cassidy.boldly

import java.io.File

private var bad = 0
private fun ok(what: String, yes: Boolean) { if (!yes) { bad++; println("FAIL $what") } else println("ok   $what") }
private fun kinds(t: String) = Facts.of(t).map { it.kind + ":" + it.said }

fun main() {
    // ---- what's worth keeping ----
    val plumber = "Hi it's Dave. Boiler needs a new pump, £180 fitted. I'll come Thursday at 10 if that works"
    val f = kinds(plumber)
    ok("plumber: price, day and promise $f", f.contains("money:£180") && f.any { it.startsWith("when:Thursday at 10") } && f.any { it.startsWith("promise:I'll come") })
    ok("lev and euros ${kinds("Rent is 950 лв, deposit 400 euros")}", kinds("Rent is 950 лв, deposit 400 euros").count { it.startsWith("money:") } == 2)
    ok("a date and a time ${kinds("Your appointment is on 12th January at 2:30pm")}", kinds("Your appointment is on 12th January at 2:30pm").let { k -> k.any { it == "when:12th January" } && k.any { it.startsWith("when:") && "2:30" in it } })
    ok("a phone number", kinds("Call me on 07700 900123").any { it.startsWith("phone:") })
    ok("an address", kinds("Meet at 14 Baker Street").any { it == "place:14 Baker Street" })
    ok("a postcode", kinds("It's at SW1A 1AA").any { it.startsWith("place:SW1A 1AA") })
    ok("a warranty", kinds("The boiler has a 5 year warranty").any { it.startsWith("promise:warranty") })
    ok("chat with nothing in it: nothing", Facts.of("haha yes 😂 that's so true").isEmpty())
    ok("'ok thanks': nothing", Facts.of("ok thanks!").isEmpty())
    ok("newsletters: nothing", Facts.of("Sale ends Sunday! 50% off everything, £10 vouchers. Unsubscribe").isEmpty())
    ok("percent is not a time", kinds("battery at 15%").none { it.startsWith("when:") })

    // ---- the question's words ----
    ok("question words ${Facts.words("What did the plumber say about the boiler?")}", Facts.words("What did the plumber say about the boiler?") == listOf("plumber", "boiler"))
    ok("how much wants a price", "money" in Facts.wants("how much was the boiler?"))

    // ---- keeping ----
    val now = 1_800_000_000_000L
    val day = 24 * 3_600_000L
    val file = File.createTempFile("memory", ".json").apply { delete(); deleteOnExit() }
    val m = Memory(file)
    fun seen(id: String, pkg: String, who: String, text: String, at: Long) = Seen(id, pkg, if (pkg == "com.whatsapp") "WhatsApp" else "Signal", who, text, at)
    val entries = listOf(
        seen("1", "com.whatsapp", "Dave Plumber", plumber, now - 40 * day),
        seen("2", "com.whatsapp", "Maria", "lol", now - 2 * day),
        seen("3", "org.thoughtcrime.securesms", "Teo", "Dinner Friday at 8? I'll book", now - 5 * day),
        seen("4", "com.whatsapp", "Mum", "The boiler man rang, said he'll be late", now - 1 * day),
        Seen("5", "com.google.android.dialer", "Phone", "Dave Plumber", "Missed call", now, call = true),
        seen("6", "com.strava", "Strava", "Run on Tuesday at 7am", now),
    )
    m.add(entries, 0, now)
    ok("off keeps nothing", m.read(now).isEmpty())
    m.add(entries, 90, now, hide = setOf("com.strava"))
    val all = m.read(now, 90)
    ok("keeps only messages with something in them ${all.map { it.who }}", all.map { it.who } == listOf("Mum", "Teo", "Dave Plumber"))
    m.add(entries, 90, now, hide = setOf("com.strava"))
    ok("same message once", m.read(now, 90).count { it.id == "1" } == 1)

    // ---- finding ----
    val plumberSaid = Memory.find(all, "What did the plumber say about the boiler?")
    ok("the plumber's boiler message first ${plumberSaid.map { it.who }}", plumberSaid.firstOrNull()?.id == "1")
    ok("shows the original words", plumberSaid.first().text == plumber)
    ok("how much did Dave say: Dave's price", Memory.find(all, "how much did Dave say").firstOrNull()?.id == "1")
    ok("when is dinner with Teo", Memory.find(all, "when is dinner with Teo").firstOrNull()?.id == "3")
    ok("boilers matches boiler", Memory.find(all, "boilers").map { it.id }.toSet() == setOf("1", "4"))
    ok("words not there: nothing", Memory.find(all, "dentist appointment").isEmpty())

    // ---- going ----
    ok("older than 30 days goes when keeping 30", m.read(now, 30).none { it.id == "1" })
    m.tidy(30, now)
    ok("tidy drops it for good", m.read(now, 90).none { it.id == "1" })
    m.forget("3", now)
    ok("forget one ${m.read(now, 90).map { it.id }}", m.read(now, 90).map { it.id } == listOf("4"))
    m.tidy(0, now)
    ok("turning it off forgets everything", !file.exists())

    println(if (bad == 0) "memory: all good" else "memory: $bad failed")
    if (bad > 0) kotlin.system.exitProcess(1)
}
