package casa.cassidy.boldly

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// The morning brief and the evening wrap: when they're due and what they
// say. Pure (no Android), checked by test/catchup. Gentle: shown in place of
// catch-up's line, once a morning and once an evening, until put away.
class Event(val title: String, val begin: Long, val where: String = "", val allDay: Boolean = false)

object Brief {
    class Row(val mark: String, val what: String, val sub: String)
    class Said(val kind: String, val hello: String, val says: String, val rows: List<Row>)

    // "morning" 5:00 to 10:59, "evening" 18:00 to 23:59, each once a day
    // (`done` holds the day keys already put away), else null.
    fun due(now: Long, done: Set<String>): String? {
        val h = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
        val kind = when (h) { in 5..10 -> "morning"; in 18..23 -> "evening"; else -> return null }
        return kind.takeIf { key(kind, now) !in done }
    }

    fun key(kind: String, now: Long): String = kind + "-" + SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(now))

    // Since when "overnight" counts: 20:00 the evening before.
    fun overnightFrom(now: Long): Long = Calendar.getInstance().apply {
        timeInMillis = now; add(Calendar.DAY_OF_YEAR, -1); set(Calendar.HOUR_OF_DAY, 20); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun startOfDay(now: Long): Long = Calendar.getInstance().apply {
        timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun hm(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

    private fun names(list: List<String>): String = when (list.size) {
        0 -> ""; 1 -> list[0]; 2 -> "${list[0]} and ${list[1]}"
        3 -> "${list[0]}, ${list[1]} and ${list[2]}"
        else -> "${list[0]}, ${list[1]} and ${list.size - 2} others"
    }

    private fun first(who: String) = who.trim().split(Regex("\\s+")).first()

    // events: today's (morning) or tomorrow's (evening), in order. past: the
    // three-day history. waiting: who catch-up shows now. held: kept back
    // by quiet times. sees / calendar: whether Boldly may read notifications
    // and the calendar; without them it says nothing about either, rather
    // than "nothing" it can't know.
    fun say(kind: String, now: Long, events: List<Event>, past: List<Seen>, waiting: List<String>, held: Int = 0, me: String = "", sees: Boolean = true, calendar: Boolean = true): Said {
        val firstEvent = events.firstOrNull { !it.allDay && (kind == "evening" || it.begin >= now - 30 * 60_000L) }
        val rows = ArrayList<Row>()
        val parts = ArrayList<String>()
        if (kind == "morning") {
            val hello = if (me.isBlank()) "Good morning." else "Good morning, ${first(me)}."
            if (firstEvent != null) {
                parts.add("First up: ${firstEvent.title} at ${hm(firstEvent.begin)}.")
                rows.add(Row(hm(firstEvent.begin), firstEvent.title, firstEvent.where.ifEmpty { "first thing today" }))
            } else if (calendar) parts.add("Nothing on your calendar this morning.")
            val night = past.filter { it.at >= overnightFrom(now) && it.at <= now }
            val wrote = night.filter { !it.call }.map { first(it.who) }.distinct()
            val called = night.filter { it.call }.map { first(it.who) }.distinct()
            val bits = listOfNotNull(wrote.takeIf { it.isNotEmpty() }?.let { "${names(it)} wrote" }, called.takeIf { it.isNotEmpty() }?.let { "${names(it)} called" })
            if (bits.isNotEmpty()) {
                parts.add("Overnight ${bits.joinToString(", ")}.")
                rows.add(Row("·", "Overnight", bits.joinToString(", ").replaceFirstChar { it.uppercase() }))
            } else if (sees) parts.add("Nothing came in overnight.")
            if (held > 0) { parts.add("I held $held until now."); rows.add(Row("◌", "Held overnight", "$held, in catch-up now")) }
            return Said(kind, hello, parts.joinToString(" "), rows)
        }
        val hello = if (me.isBlank()) "Evening." else "Evening, ${first(me)}."
        val still = waiting.map { first(it) }.distinct()
        if (still.isNotEmpty()) { parts.add("Still waiting: ${names(still)}."); rows.add(Row("·", "Still waiting", names(still))) }
        else if (sees) parts.add("Nothing's waiting.")
        val today = past.filter { it.at >= startOfDay(now) && it.at <= now }
        if (today.isNotEmpty()) {
            val from = today.map { it.who }.distinct().size
            rows.add(Row("✓", "Today", "${today.size} came in, from $from ${if (from == 1) "person or app" else "people and apps"}"))
        }
        if (firstEvent != null) {
            parts.add("Tomorrow starts with ${firstEvent.title} at ${hm(firstEvent.begin)}.")
            rows.add(Row(hm(firstEvent.begin), firstEvent.title, firstEvent.where.ifEmpty { "tomorrow" }))
        } else if (calendar) parts.add("Nothing on tomorrow morning.")
        if (held > 0) { parts.add("I'm holding $held."); rows.add(Row("◌", "Holding", "$held until your quiet time ends")) }
        return Said(kind, hello, parts.joinToString(" "), rows)
    }
}
