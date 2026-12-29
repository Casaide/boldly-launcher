package casa.cassidy.boldly.kit

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.CalendarContract
import casa.cassidy.boldly.Problem
import casa.cassidy.boldly.Verb
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.TimeZone

// The calendar domain (event.list, get, create, cancel, invite), answered
// from the phone's own calendar. Cancelling deletes and inviting sends, so
// both always ask.
internal class Calendar(private val context: Context, private val front: Front) {
    private val zone = ZoneId.systemDefault()
    private val shown = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")

    val verbs: List<Verb> = listOf(
        Verb("event.list", "Events", "read", "calendar", "What's on, from today for two weeks",
            mapOf("from?" to "string", "before?" to "string", "search?" to "string")) { p ->
            val from = p.optString("from").takeIf { it.isNotEmpty() }?.let(::parse) ?: LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli()
            val before = p.optString("before").takeIf { it.isNotEmpty() }?.let(::parse) ?: (from + 14 * 86_400_000L)
            JSONObject().put("events", events(from, before, p.optString("search")))
        },
        Verb("event.get", "Event", "read", "calendar", "One event", mapOf("id" to "string & !=\"\"")) { p ->
            val id = p.optString("id")
            JSONObject().put("event", events(0, Long.MAX_VALUE / 2, "", id).optJSONObject(0) ?: throw Problem("No event $id"))
        },
        Verb("event.create", "Add event", "act", "calendar", "Adds an event to your calendar",
            mapOf("title" to "string & !=\"\"", "when" to "string & !=\"\"", "minutes?" to "int & >0 | *60", "where?" to "string"),
            would = { "Add \"${it.optString("title")}\" on ${it.optString("when")}" }) { p -> create(p) },
        Verb("event.cancel", "Cancel event", "act", "calendar", "Deletes an event from your calendar", mapOf("id" to "string & !=\"\""),
            risky = true, would = { "Delete the event ${title(it.optString("id"))}" }) { p -> cancel(p.optString("id")) },
        Verb("event.invite", "Invite", "act", "calendar", "Invites someone by email; the calendar sends it",
            mapOf("id" to "string & !=\"\"", "who" to "string & !=\"\""), risky = true,
            would = { "Invite ${it.optString("who")} to ${title(it.optString("id"))}" }) { p -> invite(p.optString("id"), p.optString("who")) },
    )

    // "2026-12-30", "2026-12-30 15:00", "2026-12-30T15:00" or an ISO instant.
    private fun parse(s: String): Long = runCatching { Instant.parse(s).toEpochMilli() }.recoverCatching {
        LocalDateTime.parse(s.trim().replace(' ', 'T')).atZone(zone).toInstant().toEpochMilli()
    }.recoverCatching { LocalDate.parse(s.trim()).atStartOfDay(zone).toInstant().toEpochMilli() }
        .getOrElse { throw Problem("When is \"$s\"? Say it like 2026-12-30 15:00") }

    private fun events(from: Long, before: Long, search: String, only: String? = null): JSONArray {
        front.need("your calendar", Manifest.permission.READ_CALENDAR)
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, from); ContentUris.appendId(it, before) }.build()
        val cols = arrayOf(CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END, CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.DESCRIPTION, CalendarContract.Instances.ALL_DAY)
        val sel = if (only != null) "${CalendarContract.Instances.EVENT_ID} = ?" else null
        val out = JSONArray()
        context.contentResolver.query(uri, cols, sel, only?.let { arrayOf(it) }, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            while (c.moveToNext() && out.length() < 200) {
                val title = c.getString(1) ?: ""
                if (search.isNotEmpty() && !title.contains(search, ignoreCase = true)) continue
                val begin = c.getLong(2)
                out.put(JSONObject().put("id", c.getLong(0).toString()).put("title", title)
                    .put("when", if (c.getInt(6) == 1) "all day ${Instant.ofEpochMilli(begin).atZone(zone).toLocalDate()}" else Instant.ofEpochMilli(begin).atZone(zone).format(shown))
                    .put("start", begin).put("end", c.getLong(3)).put("where", c.getString(4) ?: "").put("notes", c.getString(5) ?: "").put("people", JSONArray()))
                if (only != null) break
            }
        }
        return out
    }

    private fun title(id: String) = runCatching { events(0, Long.MAX_VALUE / 2, "", id).optJSONObject(0)?.optString("title") }.getOrNull()?.let { "\"$it\"" } ?: id

    private fun calendarId(): Long {
        val cols = arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL)
        var best: Long? = null
        context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, cols, "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
            arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()), null)?.use { c ->
            while (c.moveToNext()) { if (c.getInt(1) == 1) return c.getLong(0); if (best == null) best = c.getLong(0) }
        }
        return best ?: throw Problem("This phone has no calendar Boldly can write to")
    }

    private fun create(p: JSONObject): JSONObject {
        front.need("your calendar", Manifest.permission.WRITE_CALENDAR)
        val start = parse(p.optString("when"))
        val v = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId())
            put(CalendarContract.Events.TITLE, p.optString("title"))
            put(CalendarContract.Events.DTSTART, start)
            put(CalendarContract.Events.DTEND, start + p.optInt("minutes", 60) * 60_000L)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            p.optString("where").takeIf { it.isNotEmpty() }?.let { put(CalendarContract.Events.EVENT_LOCATION, it) }
        }
        val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v) ?: throw Problem("The calendar didn't take the event")
        return JSONObject().put("event", events(start - 1, start + 1, "", ContentUris.parseId(uri).toString()).optJSONObject(0) ?: JSONObject().put("id", ContentUris.parseId(uri).toString()))
    }

    private fun cancel(id: String): JSONObject {
        front.need("your calendar", Manifest.permission.WRITE_CALENDAR)
        val n = context.contentResolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id.toLongOrNull() ?: throw Problem("No event $id")), null, null)
        if (n == 0) throw Problem("No event $id")
        return JSONObject().put("done", true)
    }

    private fun invite(id: String, who: String): JSONObject {
        front.need("your calendar", Manifest.permission.WRITE_CALENDAR)
        if (!who.contains('@')) throw Problem("Invite whom? Give an email address")
        val v = ContentValues().apply {
            put(CalendarContract.Attendees.EVENT_ID, id.toLongOrNull() ?: throw Problem("No event $id"))
            put(CalendarContract.Attendees.ATTENDEE_EMAIL, who)
            put(CalendarContract.Attendees.ATTENDEE_RELATIONSHIP, CalendarContract.Attendees.RELATIONSHIP_ATTENDEE)
            put(CalendarContract.Attendees.ATTENDEE_TYPE, CalendarContract.Attendees.TYPE_REQUIRED)
            put(CalendarContract.Attendees.ATTENDEE_STATUS, CalendarContract.Attendees.ATTENDEE_STATUS_INVITED)
        }
        context.contentResolver.insert(CalendarContract.Attendees.CONTENT_URI, v) ?: throw Problem("The calendar didn't take the invite")
        return JSONObject().put("done", true)
    }
}
