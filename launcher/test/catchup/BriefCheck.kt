package casa.cassidy.boldly

import java.util.Calendar

private var miss = 0
private fun expect(what: String, yes: Boolean) { if (!yes) { miss++; println("FAIL $what") } else println("ok   $what") }

private fun at(h: Int, m: Int = 0, dayOffset: Int = 0): Long = Calendar.getInstance().apply {
    set(2026, Calendar.DECEMBER, 30, h, m, 0); set(Calendar.MILLISECOND, 0); add(Calendar.DAY_OF_YEAR, dayOffset)
}.timeInMillis

fun main() {
    expect("morning at 7", Brief.due(at(7), emptySet()) == "morning")
    expect("once a morning", Brief.due(at(8), setOf(Brief.key("morning", at(7)))) == null)
    expect("nothing at 14", Brief.due(at(14), emptySet()) == null)
    expect("evening at 20", Brief.due(at(20), emptySet()) == "evening")
    expect("nothing at 3", Brief.due(at(3), emptySet()) == null)

    val past = listOf(
        Seen("a", "com.whatsapp", "WhatsApp", "Maria Petrova", "Lunch?", at(23, 10, -1)),
        Seen("b", "org.thoughtcrime.securesms", "Signal", "Teo", "Late", at(6, 50)),
        Seen("c", "com.google.android.dialer", "Phone", "Mum", "Missed call", at(6, 55), call = true),
        Seen("d", "com.whatsapp", "WhatsApp", "Ana", "Old", at(15, 0, -1)),
    )
    val events = listOf(Event("Standup", at(9, 30), "Office"), Event("Holiday", at(0), allDay = true))
    val m = Brief.say("morning", at(7, 10), events, past, emptyList())
    expect("morning says: ${m.says}", m.says == "First up: Standup at 09:30. Overnight Maria and Teo wrote, Mum called.")
    expect("morning rows: event and overnight", m.rows.size == 2 && m.rows[0].what == "Standup")
    val quiet = Brief.say("morning", at(7), emptyList(), emptyList(), emptyList())
    expect("quiet morning: ${quiet.says}", quiet.says == "Nothing on your calendar this morning. Nothing came in overnight.")
    val e = Brief.say("evening", at(21), listOf(Event("Dentist", at(8, 45, 1))), past, listOf("Maria Petrova"))
    expect("evening says: ${e.says}", e.says == "Still waiting: Maria. Tomorrow starts with Dentist at 08:45.")
    expect("evening counts today", e.rows.any { it.what == "Today" && it.sub.startsWith("2 came in") })
    // Without notification or calendar access it says nothing about them, not "nothing".
    val blind = Brief.say("evening", at(21), emptyList(), emptyList(), emptyList(), sees = false, calendar = false)
    expect("no access: no \"Nothing's waiting\"", "waiting" !in blind.says && "tomorrow" !in blind.says)
    val blindMorning = Brief.say("morning", at(7), emptyList(), emptyList(), emptyList(), sees = false, calendar = false)
    expect("no access: no \"overnight\" or calendar", "overnight" !in blindMorning.says && "calendar" !in blindMorning.says)

    if (miss > 0) { println("$miss failed"); kotlin.system.exitProcess(1) }
    println("all passed")
}
