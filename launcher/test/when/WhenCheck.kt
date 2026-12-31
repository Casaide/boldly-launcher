package casa.cassidy.boldly

import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone
import kotlin.system.exitProcess

// Checks When.kt: how starts read, when time.at next comes, the safety stop.
private var bad = 0
private var good = 0
private fun check(what: String, got: Any?, want: Any?) {
    if (got == want) good++ else { bad++; println("FAIL $what\n     got  $got\n     want $want") }
}

private val zone = TimeZone.getTimeZone("Europe/Sofia")
private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long = Calendar.getInstance(zone).apply { clear(); set(y, mo - 1, d, h, mi, 0) }.timeInMillis

fun main() {
    val titles = mapOf("bluetooth.connected" to "A Bluetooth device connects")
    fun words(start: String) = When.words(When.of(JSONObject("{start: $start}"))!!, titles::get)
    check("every", words("{every: \"15m\"}"), "every 15 minutes")
    check("every 1h", words("{every: \"1h\"}"), "every hour")
    check("at", words("{at: \"7:30\"}"), "every day at 7:30")
    check("at weekdays", words("{at: \"7:30\", days: \"weekdays\"}"), "at 7:30 on weekdays")
    check("at days", words("{at: \"9:00\", days: \"sat,sun\"}"), "at 9:00 on Saturdays and Sundays")
    check("when", words("{when: {event: \"bluetooth.connected\", as: \"device\"}}"), "when a Bluetooth device connects")
    check("when unknown", words("{when: {event: \"lora.message\"}}"), "when lora.message")
    check("as default", When.of(JSONObject("{start: {when: {event: \"x.y\"}}}"))!!.as_, "event")
    check("none", When.of(JSONObject("{steps: []}")), null)
    check("round trip", When.of(JSONObject().put("start", When.of(JSONObject("{start: {at: \"6:00\", days: \"weekends\"}}"))!!.json()))!!.days, "weekends")

    // 2026-12-30 is a Wednesday.
    check("later today", When.nextAt("7:30", "", at(2026, 12, 30, 6, 0), zone), at(2026, 12, 30, 7, 30))
    check("tomorrow", When.nextAt("7:30", "", at(2026, 12, 30, 8, 0), zone), at(2026, 12, 31, 7, 30))
    check("exactly now is next day", When.nextAt("7:30", "", at(2026, 12, 30, 7, 30), zone), at(2026, 12, 31, 7, 30))
    check("weekdays from Friday evening", When.nextAt("7:30", "weekdays", at(2027, 1, 1, 20, 0), zone), at(2027, 1, 4, 7, 30))
    check("weekends from Wednesday", When.nextAt("9:00", "weekends", at(2026, 12, 30, 10, 0), zone), at(2027, 1, 2, 9, 0))
    check("one day", When.nextAt("18:45", "mon", at(2026, 12, 30, 10, 0), zone), at(2027, 1, 4, 18, 45))

    val t0 = 1_000_000_000L
    var runs = emptyList<Long>()
    repeat(29) { i -> runs = When.runs(runs, t0 + i * 1000L) }
    check("29 runs is fine", When.tooMany(runs), false)
    check("30th stops it", When.tooMany(When.runs(runs, t0 + 29_000L)), true)
    check("old runs drop out", When.runs(runs, t0 + 11 * 60_000L).size, 1)

    println("$good ok, $bad failed")
    if (bad > 0) exitProcess(1)
}
