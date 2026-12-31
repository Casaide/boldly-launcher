package casa.cassidy.boldly.kit

import casa.cassidy.boldly.BootLog
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import casa.cassidy.boldly.Engine
import org.json.JSONObject

// Routines that start on their own: `start: every: "15m"` in a routine file.
// Android wakes Boldly roughly that often (inexact, so it can batch with
// other apps and spare the battery; never more often than every 5 minutes),
// and the routine runs with cause "every". sync() looks at the routines
// folder and books or cancels alarms to match; cheap when nothing changed.
object Every {
    private const val ACTION = "casa.cassidy.boldly.EVERY"

    fun sync(context: Context, routines: List<Pair<String, JSONObject>>) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("boldly-every", Context.MODE_PRIVATE)
        val want = routines.mapNotNull { (name, r) ->
            val every = r.optJSONObject("start")?.optString("every").orEmpty()
            if (every.isEmpty()) null else name to runCatching { Blocks.duration(every) }.getOrNull()?.coerceAtLeast(5 * 60_000L)
        }.filter { it.second != null && on(app, it.first) }.associate { it.first to it.second!! }
        val had = prefs.all.mapValues { (it.value as? Long) ?: 0L }
        if (want == had) return
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val edit = prefs.edit()
        (had.keys - want.keys).forEach { am.cancel(pending(app, it)); edit.remove(it) }
        want.forEach { (name, ms) ->
            if (had[name] == ms) return@forEach
            am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + ms, ms, pending(app, name))
            edit.putLong(name, ms)
        }
        edit.apply()
    }

    private fun pending(context: Context, name: String) = PendingIntent.getBroadcast(
        context, name.hashCode(),
        Intent(context, EveryReceiver::class.java).setAction(ACTION).putExtra("routine", name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    // ---- What the person sees: which routines start by themselves, when
    // they last ran and how it went, and a switch to turn one off.

    private fun state(c: Context) = c.applicationContext.getSharedPreferences("boldly-every-runs", Context.MODE_PRIVATE)

    fun on(c: Context, name: String) = !state(c).getBoolean("$name/off", false)

    // Turns a routine's own starting on or off (its file stays as it is).
    fun setOn(c: Context, name: String, on: Boolean) {
        state(c).edit().putBoolean("$name/off", !on).apply()
        Thread { runCatching { sync(c, Engine.of(c).routines()) } }.start()
    }

    // [{name, title, every, on, last (ms or 0), outcome}] for every routine with start: every.
    fun list(c: Context): org.json.JSONArray {
        val st = state(c)
        return org.json.JSONArray(Engine.of(c).routines().mapNotNull { (name, r) ->
            val every = r.optJSONObject("start")?.optString("every").orEmpty()
            if (every.isEmpty()) null else JSONObject().put("name", name).put("title", r.optString("title", name)).put("every", every)
                .put("on", on(c, name)).put("last", st.getLong("$name/at", 0)).put("outcome", st.getString("$name/outcome", ""))
        })
    }

    // "every 15 minutes, last ran 3 minutes ago" for a row under the routine.
    fun says(c: Context, name: String, every: String): String {
        val st = state(c)
        val unit = mapOf('s' to "seconds", 'm' to "minutes", 'h' to "hours", 'd' to "days")[every.last()] ?: ""
        val n = every.dropLast(1)
        val first = if (n == "1") "every " + unit.removeSuffix("s") else "every $n $unit"
        if (!on(c, name)) return "Starts by itself $first · off"
        val at = st.getLong("$name/at", 0)
        val last = if (at == 0L) "hasn't run yet" else "last ran " + android.text.format.DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), 60_000L).toString().lowercase()
        val outcome = st.getString("$name/outcome", "").orEmpty()
        return "Starts by itself $first · $last" + if (outcome.isNotEmpty() && outcome != "done") " · $outcome" else ""
    }

    internal fun ran(c: Context, name: String, outcome: String) = state(c).edit().putLong("$name/at", System.currentTimeMillis()).putString("$name/outcome", outcome).apply()

    // Alarms don't survive a restart: book them again after one.
    fun rebook(context: Context) {
        context.getSharedPreferences("boldly-every", Context.MODE_PRIVATE).edit().clear().apply()
        Thread { runCatching { Engine.of(context).let { sync(context, it.routines()) } } }.start()
    }
}

class EveryReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        BootLog.mark("every receiver ${intent.action}")
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) { Every.rebook(context); return }
        val name = intent.getStringExtra("routine") ?: return
        val done = goAsync()
        Thread {
            // A routine started by the clock may not stop to ask: if it needs
            // anything not already allowed, none of it runs, and a notice on
            // home says so, with the way to allow it or turn it off.
            try {
                if (!Every.on(context, name)) return@Thread
                val e = Engine.of(context)
                val r = e.run(name, JSONObject(), "every")
                Every.ran(context, name, if (r.ok) "done" else if (r.denied) "needs your OK" else (r.error ?: "failed"))
                if (r.denied) {
                    val title = e.routine(name)?.optString("title", name) ?: name
                    val key = "boldly-every-told/$name"
                    val told = context.getSharedPreferences("boldly-every-runs", Context.MODE_PRIVATE)
                    if (!told.getBoolean(key, false)) {
                        told.edit().putBoolean(key, true).apply()
                        Notices.tell(context, JSONObject().put("title", "$title didn't run")
                            .put("text", "It starts by itself, but needs your OK first. Run it once and choose Always, or turn off its starting.")
                            .put("open", "/routines/$name"))
                    }
                } else if (r.ok) context.getSharedPreferences("boldly-every-runs", Context.MODE_PRIVATE).edit().remove("boldly-every-told/$name").apply()
            } catch (_: Exception) {} finally { done.finish() }
        }.start()
    }
}
