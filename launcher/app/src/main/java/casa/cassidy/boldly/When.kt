package casa.cassidy.boldly

import org.json.JSONObject
import java.util.Calendar

// The plain parts of routines that start by themselves, kept apart from
// Android so they can be tested on their own (test/when): how a start reads
// in words, when "time.at" next comes round, and the safety stop.
object When {
    // A routine's start, from its file: {every}, {at, days} or {when}.
    class Start(val kind: String, val every: String = "", val at: String = "", val days: String = "", val event: String = "", val as_: String = "") {
        fun json(): JSONObject = when (kind) {
            "every" -> JSONObject().put("every", every)
            "at" -> JSONObject().put("at", at).apply { if (days.isNotEmpty()) put("days", days) }
            else -> JSONObject().put("when", JSONObject().put("event", event).apply { if (as_.isNotEmpty() && as_ != "event") put("as", as_) })
        }
    }

    fun of(r: JSONObject?): Start? {
        val s = r?.optJSONObject("start") ?: return null
        s.optString("every").takeIf { it.isNotEmpty() }?.let { return Start("every", every = it) }
        s.optString("at").takeIf { it.isNotEmpty() }?.let { return Start("at", at = it, days = s.optString("days")) }
        s.optJSONObject("when")?.optString("event")?.takeIf { it.isNotEmpty() }?.let { return Start("when", event = it, as_ = s.optJSONObject("when")!!.optString("as").ifEmpty { "event" }) }
        return null
    }

    // "every 15 minutes", "at 7:30 on weekdays", "when a Bluetooth device connects".
    fun words(s: Start, title: (String) -> String?): String = when (s.kind) {
        "every" -> {
            val unit = mapOf('m' to "minutes", 'h' to "hours", 'd' to "days")[s.every.last()] ?: ""
            val n = s.every.dropLast(1)
            if (n == "1") "every " + unit.removeSuffix("s") else "every $n $unit"
        }
        "at" -> (if (s.days.isEmpty()) "every day at " else "at ") + s.at + daysWords(s.days).let { if (it.isEmpty()) "" else " $it" }
        else -> "when " + (title(s.event)?.replaceFirstChar { it.lowercase() } ?: s.event)
    }

    fun daysWords(days: String): String = when (days) {
        "" -> ""
        "weekdays" -> "on weekdays"
        "weekends" -> "at weekends"
        else -> "on " + days.split(",").map { NAMES[it] ?: it }.let { if (it.size == 1) it[0] else it.dropLast(1).joinToString(", ") + " and " + it.last() }
    }
    private val NAMES = mapOf("mon" to "Mondays", "tue" to "Tuesdays", "wed" to "Wednesdays", "thu" to "Thursdays", "fri" to "Fridays", "sat" to "Saturdays", "sun" to "Sundays")

    // Calendar's day numbers for a days field; all seven for "".
    fun dayNumbers(days: String): Set<Int> = when (days) {
        "", "daily" -> (1..7).toSet()
        "weekdays" -> setOf(Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY)
        "weekends" -> setOf(Calendar.SATURDAY, Calendar.SUNDAY)
        else -> days.split(",").mapNotNull { mapOf("sun" to 1, "mon" to 2, "tue" to 3, "wed" to 4, "thu" to 5, "fri" to 6, "sat" to 7)[it] }.toSet()
    }

    // The next time "at" comes round after now (ms), on one of its days.
    fun nextAt(at: String, days: String, now: Long, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Long {
        val (h, m) = at.split(":").map { it.toInt() }
        val ok = dayNumbers(days)
        val c = Calendar.getInstance(zone).apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
        repeat(8) { if (c.get(Calendar.DAY_OF_WEEK) in ok) return c.timeInMillis; c.add(Calendar.DAY_OF_YEAR, 1) }
        return c.timeInMillis
    }

    // The safety stop: a routine that ran LIMIT times in WINDOW turns itself
    // off (most likely it starts itself, or an event keeps coming).
    const val LIMIT = 30
    const val WINDOW = 10 * 60_000L

    // The runs kept for the check, with this one: the ones inside the window.
    fun runs(before: List<Long>, now: Long) = (before + now).filter { now - it < WINDOW }.takeLast(LIMIT)
    fun tooMany(runs: List<Long>) = runs.size >= LIMIT
}
