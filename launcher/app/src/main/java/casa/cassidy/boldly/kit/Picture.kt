package casa.cassidy.boldly.kit

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

// What an answer is, as it is drawn: picked from its shape, never written
// by the capability (Subroutine's compose.PictureOf). A list whose items have a signal is a plot, a percent
// meters, a state a board, any other list a table; numbers in a row are a
// trace, one number a readout, a place (lat/lon) a place, one thing its
// fields, anything else raw. A verb may say otherwise in Picture.HINTS.
class Picture(
    val kind: String,                 // plot, bars, meters, board, table, trace, readout, place, fields, raw, "" for nothing
    val views: List<String>,          // the kinds that fit, the first one picked
    val field: String = "",           // the field drawn: rssi, percent, status
    val unit: String = "",
    val good: String = "",            // a state's value that means all is well
    val marks: List<Mark> = emptyList(),
    val series: List<Double> = emptyList(),
    val number: Double? = null,
    val fields: List<Pair<String, String>> = emptyList(),
    val place: JSONObject? = null,
    val raw: String = "",
    val says: String = "",
    val time: String = "",            // the field holding each item's time, for a chart over time
    val rings: JSONObject = JSONObject(), // how Rings places the items (see Rings): ring, near, far, steps, centre…
) {
    class Mark(val label: String, val value: Double?, val state: String?, val item: JSONObject)

    fun asKind(k: String) = if (k in views) Picture(k, views, field, unit, good, marks, series, number, fields, place, raw, says, time, rings) else this

    // How a field is known: by its name, as the entities type them.
    private class Kind(val kind: String, val unit: String, val good: String = "")

    // Per verb: which field holds the list, and what kind its items' field is.
    class Hint(val items: String = "", val field: String = "", val kind: String = "", val unit: String = "", val noun: String = "", val time: String = "", val rings: JSONObject? = null)

    companion object {
        val HINTS = mapOf(
            "wifi.scan" to Hint("networks", "rssi", "signal", "dBm", "networks"),
            "bluetooth.scan" to Hint("devices", "rssi", "signal", "dBm", "things"),
            "radio.scan" to Hint("radios", "rssi", "signal", "dBm", "radios"),
            "net.scan" to Hint("hosts", noun = "machines"),
            "net.ping" to Hint(field = "status", kind = "state"),
            "sensors.list" to Hint("sensors", noun = "sensors"),
            "sensors.read" to Hint("readings", noun = "readings"),
            "event.list" to Hint("events", noun = "events"),
            "notice.list" to Hint("notices", noun = "notices"),
            "app.list" to Hint("apps", noun = "apps"),
            "notification.list" to Hint("notifications", noun = "notifications"),
        )

        private val SIGNAL = setOf("rssi", "signal", "cn0", "snr", "level_dbm")
        private val PERCENT = setOf("percent", "level", "battery", "volume")
        private val STATE = setOf("status", "state", "health")
        private val NAME = listOf("name", "title", "label", "ssid", "id", "address")
        private val STEPS = setOf("hops", "steps", "jumps")
        private val TIME = listOf("time", "at", "when", "timestamp", "ts", "date", "t")

        // hint: what a file's part says about its data (items, field, kind,
        // unit, time, rings), over the verb's own.
        fun of(verb: String, v: Any?, given: Hint? = null): Picture {
            if (v == null || v == JSONObject.NULL || v == Unit) return Picture("", emptyList(), says = "Done")
            val hint = given ?: HINTS[verb]
            var x: Any? = v
            var field = ""
            var noun = hint?.noun.orEmpty()
            // A one-key wrapper ({"networks": [...]}, {"place": {...}}) is its inside.
            if (x is JSONObject) {
                val items = hint?.items?.takeIf { it.isNotEmpty() } ?: listKey(x)
                if (items != null && x.opt(items) is JSONArray) { if (noun.isEmpty()) noun = items; x = x.get(items) }
                else if (x.length() == 1) {
                    val k = x.keys().next(); val inner = x.get(k)
                    if (inner is Number) { x = inner.toDouble(); if (k != "value") field = k }
                    else if (inner is JSONObject || inner is JSONArray) { x = inner; if (inner is JSONArray && noun.isEmpty()) noun = k }
                }
            }
            val raw = runCatching { if (v is JSONObject) v.toString(2) else if (v is JSONArray) v.toString(2) else v.toString() }.getOrDefault("")
            return when (x) {
                is Number -> {
                    val n = x.toDouble(); val unit = unitOf(field)
                    Picture("readout", listOf("readout", "raw"), field, unit, number = n, raw = raw, says = say(n) + if (unit.isNotEmpty()) " $unit" else "")
                }
                is Boolean -> Picture("fields", listOf("fields", "raw"), fields = listOf("" to if (x) "Yes" else "No"), raw = raw, says = if (x) "Yes" else "No")
                is String -> Picture("fields", listOf("fields", "raw"), fields = listOf("" to x), raw = raw, says = x)
                is JSONArray -> {
                    val nums = (0 until x.length()).map { (x.opt(it) as? Number)?.toDouble() }
                    if (x.length() > 0 && nums.all { it != null }) Picture("trace", listOf("trace", "raw"), series = nums.map { it!! }, raw = raw, says = "${x.length()} readings, last ${say(nums.last()!!)}")
                    else list(x, hint, noun, raw)
                }
                is JSONObject -> {
                    if (isPlace(x)) place(x, raw)
                    else {
                        val keys = x.keys().asSequence().toList().sortedWith(compareBy({ rank(it) }, { it }))
                        val fs = keys.map { it to say(x.get(it)) }
                        val n = NAME.firstNotNullOfOrNull { k -> x.optString(k).takeIf { it.isNotEmpty() } }
                        Picture("fields", listOf("fields", "raw"), fields = fs, raw = raw,
                            says = n?.let { name -> fs.firstOrNull { it.first !in NAME }?.let { "$name: ${it.second}" } ?: name } ?: fs.take(2).joinToString(", ") { "${words(it.first)} ${it.second}" })
                    }
                }
                else -> Picture("raw", listOf("raw"), raw = raw, says = raw.take(80))
            }
        }

        private fun listKey(o: JSONObject) = o.keys().asSequence().firstOrNull { o.opt(it) is JSONArray && o.length() <= 3 }

        private fun list(a: JSONArray, hint: Hint?, noun: String, raw: String): Picture {
            val items = (0 until a.length()).map { a.opt(it) as? JSONObject ?: JSONObject().put("value", a.opt(it)) }
            val keys = items.firstOrNull()?.keys()?.asSequence()?.toSet().orEmpty()
            val label = { o: JSONObject -> NAME.firstNotNullOfOrNull { k -> o.optString(k).takeIf { it.isNotEmpty() && it != "null" } } ?: say(o.opt("value")) }
            // The field to draw: the verb's hint, else signal, then percent, then state, by name.
            val (f, k) = when {
                hint != null && hint.field.isNotEmpty() && hint.kind.isNotEmpty() -> hint.field to Kind(hint.kind, hint.unit, if (hint.kind == "state") "ok" else "")
                else -> keys.firstOrNull { it in SIGNAL }?.let { it to Kind("signal", if (it == "cn0" || it == "snr") "dB" else "dBm") }
                    ?: keys.firstOrNull { it in PERCENT }?.let { it to Kind("percent", "%") }
                    ?: keys.firstOrNull { it in STATE }?.let { it to Kind("state", "", "ok") }
                    ?: ("" to null)
            }
            // Any other field that is a number in most items can be drawn as bars.
            val number = f.ifEmpty { hint?.field.orEmpty() }.ifEmpty { keys.filter { key -> key !in TIME && key != "id" && items.count { it.opt(key) is Number } * 2 > items.size }.firstOrNull { it !in NAME }.orEmpty() }
            val marks = items.map { o -> Mark(label(o), (o.opt(number) as? Number)?.toDouble(), (o.opt(f) as? String), o) }
            val what = noun.ifEmpty { "items" }.let { if (items.size == 1) it.removeSuffix("s") else it }
            if (items.isEmpty()) return Picture("table", listOf("table", "raw"), raw = raw, says = "No ${noun.ifEmpty { "items" }}")
            // Items that each carry a time and a number are a line over time, shown first.
            val time = hint?.time?.takeIf { it.isNotEmpty() } ?: TIME.firstOrNull { t -> items.count { it.has(t) && whenOf(it.opt(t)) != null } * 2 > items.size }.orEmpty()
            val chart = if (time.isNotEmpty() && number.isNotEmpty() && marks.count { it.value != null } >= 2) listOf("chart") else emptyList()
            val given = hint?.rings
            // Steps away (hops) or a "here": rings first, each step a ring.
            val stepKey = keys.firstOrNull { it in STEPS }
            if (k == null && (stepKey != null || items.any { it.opt("here") is Boolean })) {
                val near = items.count { it.optBoolean("here") }
                return Picture("rings", listOf("rings", "table", "raw"), stepKey.orEmpty(), marks = marks, raw = raw, rings = given ?: JSONObject().put("steps", true).apply { if (stepKey != null) put("ring", stepKey) },
                    says = "${items.size} $what" + if (near > 0) ", $near close by" else "")
            }
            val ringsOf = { f2: String -> given ?: JSONObject().put("ring", f2) }
            return when (k?.kind) {
                "signal" -> {
                    val top = marks.filter { it.value != null }.maxByOrNull { it.value!! }
                    Picture((chart + "plot").first(), chart + listOf("plot", "nearby", "table", "raw"), f, k.unit, marks = if (chart.isEmpty()) marks.sortedByDescending { it.value ?: -999.0 } else marks, raw = raw, time = time,
                        rings = given ?: JSONObject().put("ring", f).put("near", if (k.unit == "dB") 50 else -35).put("far", if (k.unit == "dB") 0 else -100).put("caption", "Nearer the middle: stronger signal. Not direction."),
                        says = "${items.size} $what" + (top?.let { ", strongest ${it.label} at ${say(it.value!!)} ${k.unit}" } ?: ""))
                }
                "percent" -> Picture((chart + "meters").first(), chart + listOf("meters", "table", "raw"), f, k.unit, marks = marks, raw = raw, time = time, says = "${items.size} $what")
                "state" -> {
                    val bad = marks.count { it.state != null && it.state != k.good }
                    Picture("board", listOf("board", "table", "raw"), f, good = k.good, marks = marks, raw = raw,
                        says = if (items.size == 1) "${marks[0].label} is ${marks[0].state}" else if (bad == 0) "All ${items.size} $what ${k.good}" else "$bad of ${items.size} $what not ${k.good}")
                }
                else -> Picture((chart + "table").first(), chart + listOf("table") + (if (number.isNotEmpty() && chart.isEmpty()) listOf("bars", "rings") else emptyList()) + "raw", number, unitOf(number), marks = marks, raw = raw, time = time, rings = ringsOf(number),
                    says = "${items.size} $what" + marks.take(3).joinToString(", ", ": ") { it.label }.takeIf { marks.any { m -> m.label.isNotEmpty() } }.orEmpty())
            }
        }

        // A time as milliseconds: epoch seconds or milliseconds, or an ISO date ("2026-12-31T10:00:00Z").
        fun whenOf(v: Any?): Long? = when (v) {
            is Number -> v.toDouble().let { if (it > 1e11) it.toLong() else if (it > 1e8) (it * 1000).toLong() else null }
            is String -> runCatching { java.time.OffsetDateTime.parse(v).toInstant().toEpochMilli() }.getOrNull()
                ?: runCatching { java.time.Instant.parse(v).toEpochMilli() }.getOrNull()
                ?: runCatching { java.time.LocalDateTime.parse(v).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
            else -> null
        }

        private fun isPlace(o: JSONObject) = (o.has("lat") || o.has("latitude")) && (o.has("lon") || o.has("lng") || o.has("longitude"))

        private fun place(o: JSONObject, raw: String): Picture {
            val lat = o.optDouble("lat", o.optDouble("latitude")); val lon = o.optDouble("lon", o.optDouble("lng", o.optDouble("longitude")))
            val acc = o.optDouble("accuracy", Double.NaN)
            val p = JSONObject().put("lat", lat).put("lon", lon).apply { if (!acc.isNaN()) put("accuracy", acc) }
            val fs = listOf("Latitude" to "%.5f".format(lat), "Longitude" to "%.5f".format(lon)) +
                (if (!acc.isNaN()) listOf("Within" to "${acc.toInt()} m") else emptyList()) +
                o.keys().asSequence().filter { it !in setOf("lat", "lon", "lng", "latitude", "longitude", "accuracy") }.map { words(it) to say(o.get(it)) }.toList()
            return Picture("place", listOf("place", "fields", "raw"), place = p, fields = fs, raw = raw,
                says = "Near %.4f, %.4f".format(lat, lon) + if (!acc.isNaN()) ", within ${acc.toInt()} m" else "")
        }

        private fun rank(k: String) = when (k) { "name", "title", "label" -> 0; "id" -> 2; else -> 1 }

        private fun unitOf(f: String) = when (f.lowercase()) { "percent", "level" -> "%"; "rssi" -> "dBm"; "metres", "meters", "accuracy" -> "m"; "celsius" -> "°C"; "fahrenheit" -> "°F"; "watts" -> "W"; "volts" -> "V"; else -> "" }

        fun words(k: String) = k.replace('_', ' ').replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase().replaceFirstChar { it.uppercase() }

        fun say(v: Any?): String = when (v) {
            null, JSONObject.NULL -> "nothing"
            is Double -> if (v % 1 == 0.0 && abs(v) < 1e12) v.toLong().toString() else "%.2f".format(v).trimEnd('0').trimEnd('.')
            is Float -> say(v.toDouble())
            is Boolean -> if (v) "yes" else "no"
            is JSONArray -> if (v.length() == 0) "none" else if (v.length() <= 4 && (0 until v.length()).all { v.opt(it) !is JSONObject }) (0 until v.length()).joinToString(", ") { say(v.opt(it)) } else "${v.length()} items"
            is JSONObject -> NAME.firstNotNullOfOrNull { k -> v.optString(k).takeIf { it.isNotEmpty() } } ?: "${v.length()} fields"
            else -> v.toString()
        }
    }
}
