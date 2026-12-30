package casa.cassidy.boldly

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import casa.cassidy.boldly.kit.Every
import casa.cassidy.boldly.kit.Notices
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

// Routines that start by themselves: at a time of day (time.at), every so
// often (time.every, kit/Every.kt) or when something happens (when <event>).
// One switch for each, kept with Every's ("<name>/off"), "Not today" to
// skip the rest of the day, and a safety stop for one that runs too often.
// A run that does something leaves a card on home saying what and why.
object Starts {
    const val AT = "casa.cassidy.boldly.AT"

    private fun state(c: Context) = c.applicationContext.getSharedPreferences("boldly-every-runs", Context.MODE_PRIVATE)

    fun on(c: Context, name: String) = Every.on(c, name)

    fun setOn(c: Context, name: String, on: Boolean) {
        state(c).edit().putBoolean("$name/off", !on).remove("$name/until").apply { if (on) remove("$name/stopped").remove("$name/runs") }.apply()
        Thread { runCatching { sync(c) } }.start()
    }

    // Skips the rest of today; it starts again tomorrow by itself.
    fun notToday(c: Context, name: String) {
        val t = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }
        state(c).edit().putLong("$name/until", t.timeInMillis).apply()
    }

    fun paused(c: Context, name: String) = state(c).getLong("$name/until", 0) > System.currentTimeMillis()

    // The event's title, for the words ("when a Bluetooth device connects").
    fun eventTitle(id: String) = Events.of(id)?.title

    // [{name, title, start, says, on}] for every routine that starts by itself.
    fun list(c: Context): JSONArray = JSONArray(Engine.of(c).routines().mapNotNull { (name, r) ->
        val s = When.of(r) ?: return@mapNotNull null
        JSONObject().put("name", name).put("title", r.optString("title", name)).put("start", s.json())
            .put("every", s.every).put("on", on(c, name)).put("says", says(c, name, r))
    })

    // "Starts by itself when Car connects · ran 8:12" under its name.
    fun says(c: Context, name: String, r: JSONObject): String {
        val s = When.of(r) ?: return ""
        val st = state(c)
        val first = "Starts by itself " + When.words(s, ::eventTitle)
        st.getLong("$name/stopped", 0).takeIf { it > 0 }?.let { return "$first · stopped itself: it ran ${When.LIMIT} times in 10 minutes" }
        if (!on(c, name)) return "$first · off"
        if (paused(c, name)) return "$first · off until tomorrow"
        val at = st.getLong("$name/at", 0)
        val last = if (at == 0L) "hasn't run yet" else "last ran " + android.text.format.DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), 60_000L).toString().lowercase()
        val outcome = st.getString("$name/outcome", "").orEmpty()
        return "$first · $last" + if (outcome.isNotEmpty() && outcome != "done") " · $outcome" else ""
    }

    // Books what needs booking: Every's alarms, a time.at alarm for each
    // routine with one, and places' proximity alerts. Cheap when nothing changed.
    fun sync(c: Context) {
        val app = c.applicationContext
        val all = Engine.of(app).routines()
        Every.sync(app, all)
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val booked = app.getSharedPreferences("boldly-at", Context.MODE_PRIVATE)
        val want = all.mapNotNull { (n, r) -> When.of(r)?.takeIf { it.kind == "at" && on(app, n) }?.let { n to it } }.toMap()
        val edit = booked.edit()
        (booked.all.keys - want.keys).forEach { am.cancel(pending(app, it)); edit.remove(it) }
        want.forEach { (n, s) ->
            val key = "${s.at} ${s.days}"
            if (booked.getString(n, null) == key && booked.getLong("$n/next", 0) > System.currentTimeMillis()) return@forEach
            book(app, am, n, s)
            edit.putString(n, key)
        }
        edit.apply()
        Places.watch(app)
    }

    private fun book(c: Context, am: AlarmManager, name: String, s: When.Start) {
        val next = When.nextAt(s.at, s.days, System.currentTimeMillis())
        // Inexact by up to 5 minutes, so Android can batch it with others.
        am.setWindow(AlarmManager.RTC_WAKEUP, next, 5 * 60_000L, pending(c, name))
        c.getSharedPreferences("boldly-at", Context.MODE_PRIVATE).edit().putLong("$name/next", next).apply()
    }

    private fun pending(c: Context, name: String) = PendingIntent.getBroadcast(c, ("at:$name").hashCode(),
        Intent(c, StartsReceiver::class.java).setAction(AT).putExtra("routine", name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    // A time.at alarm came: run it, and book the next one.
    fun atDue(c: Context, name: String) {
        val e = Engine.of(c)
        val r = e.routine(name) ?: return
        val s = When.of(r)?.takeIf { it.kind == "at" } ?: return
        c.getSystemService(AlarmManager::class.java)?.let { book(c, it, name, s) }
        go(c, name, r, JSONObject(), "start:time.at", "It's ${s.at}")
    }

    // Something happened: every routine on that event runs with its reading.
    fun fire(c: Context, event: String, reading: JSONObject) {
        val e = Engine.of(c)
        val why = Events.of(event)?.said?.invoke(reading) ?: event
        e.routines().forEach { (name, r) ->
            val s = When.of(r)?.takeIf { it.kind == "when" && it.event == event } ?: return@forEach
            go(c, name, r, JSONObject().put(s.as_, reading), "start:$event", why)
        }
    }

    private fun go(c: Context, name: String, r: JSONObject, args: JSONObject, cause: String, why: String) {
        if (!on(c, name) || paused(c, name)) return
        val st = state(c)
        val now = System.currentTimeMillis()
        val runs = When.runs(st.getString("$name/runs", "").orEmpty().split(",").mapNotNull { it.toLongOrNull() }, now)
        val title = r.optString("title", name)
        if (When.tooMany(runs)) {
            st.edit().putBoolean("$name/off", true).putLong("$name/stopped", now).apply()
            sync(c)
            Notices.tell(c, JSONObject().put("title", "$title stopped itself").put("text", "It ran ${When.LIMIT} times in 10 minutes, so it's off until you turn it on again.").put("open", "/ran/$name"))
            return
        }
        st.edit().putString("$name/runs", runs.joinToString(",")).apply()
        val ran = Engine.of(c).runWith(r, args, Engine.of(c).memory, cause, now)
        Every.ran(c, name, if (ran.ok) "done" else if (ran.denied) "needs your OK" else (ran.error ?: "failed"))
        when {
            ran.denied -> {
                // Told once, until it runs again.
                if (!st.getBoolean("told/$name", false)) {
                    st.edit().putBoolean("told/$name", true).apply()
                    Notices.tell(c, JSONObject().put("title", "$title didn't run")
                        .put("text", "$why, but it needs your OK first: anything that reaches other people always waits for your tap.")
                        .put("open", "/routines/$name"))
                }
            }
            ran.ok && ran.did.isNotEmpty() -> {
                st.edit().remove("told/$name").apply()
                Notices.tell(c, JSONObject().put("title", title).put("text", "$why, so it did this: ${ran.did.distinct().joinToString(", ")}.").put("open", "/ran/$name"))
            }
            ran.ok -> st.edit().remove("told/$name").apply()
        }
    }
}
