package casa.cassidy.boldly

import org.json.JSONObject
import java.util.Calendar

// Quiet times: rules in catchup.cue `quiet` that hold some things back from
// catch-up for a while, such as work email until 9 or groups after 10 pm.
// Held things aren't lost: catch-up says what's held and until when, and
// shows them once the time ends (or at once on Show now). A call, a one-time
// code, a starred person (catchup.cue `starred`) or a conversation Android
// marks as priority is never held. Pure (no Android), checked by test/catchup.
object Quiet {
    // what: "mail" | "groups" | "people" | "apps" | "all"; apps: package
    // names instead; from/until: minutes since midnight; days: 1 (Sunday)
    // to 7 (Saturday), the day the quiet time starts, empty = every day.
    class Rule(val what: Set<String>, val apps: Set<String>, val from: Int, val until: Int, val days: Set<Int>)

    private val DAYS = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat")

    private fun minutes(s: String): Int? {
        val m = Regex("^(\\d{1,2}):(\\d{2})$").find(s.trim()) ?: return null
        val h = m.groupValues[1].toInt(); val mm = m.groupValues[2].toInt()
        return if (h in 0..24 && mm in 0..59) (h * 60 + mm).coerceAtMost(24 * 60) else null
    }

    // The `quiet` list from catchup.cue; a rule that can't be read is skipped.
    fun rules(cue: JSONObject?): List<Rule> {
        val a = cue?.optJSONArray("quiet") ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            fun set(k: String) = o.optJSONArray(k)?.let { x -> (0 until x.length()).map { x.optString(it).trim().lowercase() }.filter { it.isNotEmpty() }.toSet() }
                ?: o.optString(k).trim().lowercase().takeIf { it.isNotEmpty() }?.let { setOf(it) } ?: emptySet()
            val from = minutes(o.optString("from")) ?: return@mapNotNull null
            val until = minutes(o.optString("until")) ?: return@mapNotNull null
            val apps = o.optJSONArray("apps")?.let { x -> (0 until x.length()).map { x.optString(it).trim() }.filter { it.isNotEmpty() }.toSet() } ?: emptySet()
            val what = set("what").ifEmpty { if (apps.isEmpty()) setOf("all") else emptySet() }
            Rule(what, apps, from, until, set("days").mapNotNull { d -> DAYS.indexOf(d.take(3)).takeIf { it >= 0 }?.plus(1) }.toSet())
        }
    }

    // Which kind a note is, for `what`; null = never held.
    fun kind(n: Note, starred: List<String>): String? = when {
        n.important || Catchup.isMissedCall(n) || n.category == "call" || Catchup.isCode(n) || Catchup.noise(n) -> null
        starred.any { it.isNotBlank() && Catchup.who(n).equals(it.trim(), ignoreCase = true) } -> null
        Catchup.isMail(n) -> "mail"
        n.group -> "groups"
        Catchup.talks(n) -> "people"
        else -> "apps"
    }

    // When a note held by these rules comes back, or null if it isn't held.
    fun until(n: Note, now: Long, rules: List<Rule>, starred: List<String> = emptyList()): Long? {
        if (rules.isEmpty()) return null
        val kind = kind(n, starred) ?: return null
        return rules.filter { r -> n.pkg in r.apps || "all" in r.what || kind in r.what }.mapNotNull { end(it, now) }.maxOrNull()
    }

    // The end of the quiet time `now` falls in, or null outside it.
    fun end(r: Rule, now: Long): Long? {
        val c = Calendar.getInstance().apply { timeInMillis = now }
        val m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val day = c.get(Calendar.DAY_OF_WEEK)
        val (inside, startedYesterday, endsTomorrow) = when {
            r.from == r.until -> return null
            r.from < r.until -> Triple(m >= r.from && m < r.until, false, false)
            m >= r.from -> Triple(true, false, true)
            else -> Triple(m < r.until, true, false)
        }
        if (!inside) return null
        val started = if (startedYesterday) (day + 5) % 7 + 1 else day
        if (r.days.isNotEmpty() && started !in r.days) return null
        return Calendar.getInstance().apply {
            timeInMillis = now; if (endsTomorrow) add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.MINUTE, r.until)
        }.timeInMillis
    }
}
