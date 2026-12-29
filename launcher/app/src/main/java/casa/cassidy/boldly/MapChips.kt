package casa.cassidy.boldly

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import org.json.JSONObject

// Directions and Open in maps, for anything with a place or an address: a
// result card, a calendar event's where. Tapping Directions drives; holding
// it offers walk, cycle, transit and another map app. With two or more map
// apps and none picked yet, the first tap asks which one, once, and keeps
// it in maps.cue. The tap is the person's own, so nothing else is asked;
// each hand-off is logged with its cause like any action.
object MapChips {
    private val main = Handler(Looper.getMainLooper())

    // pill(label, tap, hold) makes one chip in the host's look; said shows
    // a line ("Directions to … in Organic Maps") or a problem.
    fun fill(row: LinearLayout, w: Maps.Where, cause: String, pill: (String, () -> Unit, (() -> Unit)?) -> View, said: (String) -> Unit) {
        val maps = Maps(row.context)
        fun reset() { row.removeAllViews(); fill(row, w, cause, pill, said) }
        fun go(verb: String, by: String = "") {
            if (!maps.settled) { said("Which map app should Boldly use?"); return pick(row, maps, pill) { reset(); go(verb, by) } }
            hand(row.context, verb, w, by, cause, said)
        }
        row.addView(pill("Directions", { go("maps.directions") }, {
            row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            row.removeAllViews()
            listOf("walk" to "Walk", "cycle" to "Cycle", "transit" to "Transit").forEach { (by, t) -> row.addView(pill(t, { reset(); go("maps.directions", by) }, null)) }
            if (maps.here().size > 1) row.addView(pill("Other map app", { pick(row, maps, pill) { reset() } }, null))
        }))
        row.addView(pill("Open in maps", { go("maps.show") }, null))
    }

    // Hands it to the map app off the main thread (finding where the phone
    // is can take seconds), logs it, then says what opened on the main thread.
    fun hand(context: Context, verb: String, w: Maps.Where, by: String, cause: String, said: (String) -> Unit) {
        val maps = Maps(context)
        Thread {
            val p = JSONObject().put("name", w.name).put("to", w.text).apply { if (w.point) put("lat", w.lat).put("lon", w.lon); if (by.isNotEmpty()) put("by", by) }
            val out = runCatching {
                if (verb == "maps.directions") maps.directions(w, by, null) { Maps.here(casa.cassidy.boldly.kit.Kit.verbs(context)) } else maps.show(w)
            }
            val line = out.fold({ o ->
                (if (o.how == "directions") "Directions to ${w.label} in ${o.app.name}" else "${w.label} in ${o.app.name}") + (if (o.note.isNotEmpty()) ". ${o.note}" else "")
            }, { it.message ?: "That didn't open" })
            runCatching { Engine.of(context).record(verb, p, cause, if (out.isSuccess) "done" else line) }
            main.post { said(line) }
        }.start()
    }

    // Which map app, as chips in the same row. Picking keeps it.
    private fun pick(row: LinearLayout, maps: Maps, pill: (String, () -> Unit, (() -> Unit)?) -> View, then: () -> Unit) {
        row.removeAllViews()
        maps.here().forEach { a -> row.addView(pill(a.name, { maps.choose(a.pkg); row.removeAllViews(); then() }, null)) }
    }

    // A thing's place, when it has one: lat/lon, or an address under a
    // usual key (a calendar event's "where").
    fun whereOf(o: JSONObject): Maps.Where? {
        val name = o.optString("title", o.optString("name"))
        val lat = o.optDouble("lat", o.optDouble("latitude", Double.NaN))
        val lon = o.optDouble("lon", o.optDouble("lng", o.optDouble("longitude", Double.NaN)))
        if (!lat.isNaN() && !lon.isNaN()) return Maps.Where(lat, lon, "", name)
        val text = listOf("where", "address", "location").map { o.optString(it).trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("http") } ?: return null
        return Maps.Where.of(JSONObject().put("to", text).put("name", name))
    }
}
