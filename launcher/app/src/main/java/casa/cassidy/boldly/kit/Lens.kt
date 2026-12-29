package casa.cassidy.boldly.kit

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

// A view file's "values": a few named ways of turning a live source's raw
// answer into a number, a word or a list a part can show. Kept to a short,
// fixed list (no expressions), so a file stays readable and every platform
// can do the same. Each is { "from": source, "do": kind, ... }.
//
//   last       the newest sample of a stream: { "of": "magnet", "axis": 0 }
//   magnitude  length of a stream's newest vector: { "of": "magnet" }
//   heading    compass degrees from magnet + gravity
//   tilt       { "axis": "pitch" | "roll" } degrees from gravity
//   shake      how hard it shakes now (m/s², RMS of "linear")
//   rate       turn rate, degrees a second (gyro)
//   hz         strongest shaking frequency (zero crossings of "linear")
//   loud       mic level, dBFS (0 is loudest)
//   pitch      mic's strongest frequency, Hz
//   note       that frequency as a note name: "A4"
//   bands      mic's 48 bands, each 0..1
//   devices    Bluetooth (watch) devices, strongest first, with "metres"
//   device     one of them: { "address": "/state/target" }, with "metres" and "warmer"
//   field      any field of a read answer: { "path": "link/rssi" }
//   stir       how much a signal flickers (spread of the last few, dB)
//   sky        satellites, each with x and y on a sky plot
//   count      how many items a list value has: { "of": "valueName" }
//   scale      a number value as 0..1 between "min" and "max": { "of": "field" }
//   echo       sonar profile, nearest strong echo in metres
class Lens {
    private val memory = HashMap<String, ArrayDeque<Double>>()
    private val crossings = HashMap<String, Double>()

    fun make(spec: JSONObject, name: String, raw: JSONObject, values: JSONObject, state: JSONObject): Any? {
        // Values made from other values need no source.
        when (spec.optString("do")) {
            "count" -> return (values.opt(spec.optString("of")) as? JSONArray)?.length()
            "scale" -> return (values.opt(spec.optString("of")) as? Number)?.toDouble()?.let { v ->
                val lo = spec.optDouble("min", 0.0); val hi = spec.optDouble("max", 100.0); r2(((v - lo) / (hi - lo)).coerceIn(0.0, 1.0)) }
        }
        // "from": "mag|still" takes the first source that is running.
        val src = spec.optString("from").split('|').firstNotNullOfOrNull { raw.optJSONObject(it) } ?: return null
        val streams = src.optJSONObject("streams")
        fun row(s: String): JSONArray? = streams?.optJSONObject(s)?.optJSONArray("samples")?.let { it.optJSONArray(it.length() - 1) }
        fun vec(s: String): DoubleArray? = row(s)?.let { r -> DoubleArray(minOf(3, r.length() - 1)) { r.optDouble(it + 1) } }
        fun frames() = src.optJSONArray("frames")
        fun lastFrame() = frames()?.let { it.optJSONArray(it.length() - 1) }
        return when (spec.optString("do")) {
            "last" -> row(spec.optString("of"))?.optDouble(spec.optInt("axis", 0) + 1)?.let(::r1)
            "magnitude" -> vec(spec.optString("of", "magnet"))?.let { r1(len(it)) }
            "heading" -> {
                val m = vec("magnet"); val g = vec("gravity") ?: vec("accel")
                if (m == null || g == null) null else heading(m, g)
            }
            "tilt" -> (vec("gravity") ?: vec("accel"))?.let { g ->
                val d = Math.toDegrees(if (spec.optString("axis") == "roll") atan2(g[0], g[2]) else atan2(g[1], g[2]))
                d.roundToInt()
            }
            "shake" -> streams?.optJSONObject("linear")?.optJSONArray("samples")?.let { s ->
                if (s.length() == 0) null else r1(sqrt((0 until s.length()).sumOf { i -> s.getJSONArray(i).let { r -> (1..3).sumOf { r.optDouble(it).pow(2) } } } / s.length()))
            }
            "rate" -> vec("gyro")?.let { Math.toDegrees(len(it)).roundToInt() }
            "hz" -> streams?.optJSONObject("linear")?.optJSONArray("samples")?.let { s -> hz(name, s) }
            "loud" -> lastFrame()?.optDouble(1)?.let(::r1)
            "pitch" -> lastFrame()?.optLong(2)
            "note" -> lastFrame()?.optDouble(2)?.let(::note)
            "bands" -> lastFrame()?.let { f -> JSONArray((3 until f.length()).map { i -> ((f.optDouble(i) + 90) / 80).coerceIn(0.0, 1.0).let(::r2) }) }
            "devices" -> src.optJSONArray("devices")?.let { d -> JSONArray((0 until minOf(d.length(), 24)).map { device(d.getJSONObject(it), null) }) }
            "device" -> {
                val want = resolve(spec.opt("address"), values, state)?.toString().orEmpty()
                val d = src.optJSONArray("devices") ?: return null
                (0 until d.length()).map { d.getJSONObject(it) }.firstOrNull { it.optString("address") == want }?.let { device(it, name) }
            }
            "field" -> path(src, spec.optString("path"))
            "stir" -> (path(src, spec.optString("path", "link/rssi")) as? Number)?.toDouble()?.let { v ->
                val m = memory.getOrPut(name) { ArrayDeque() }; m.addLast(v); while (m.size > 12) m.removeFirst()
                val mean = m.average(); r1(sqrt(m.sumOf { (it - mean).pow(2) } / m.size))
            }
            "sky" -> src.optJSONArray("satellites")?.let { s ->
                JSONArray((0 until s.length()).map { i -> s.getJSONObject(i).let { o ->
                    val rr = (90 - o.optDouble("elevation")) / 90; val a = Math.toRadians(o.optDouble("azimuth"))
                    JSONObject(o.toString()).put("x", r2(rr * Math.sin(a))).put("y", r2(-rr * Math.cos(a))).put("strong", o.optDouble("cn0") >= 30)
                } })
            }
            "echo" -> src.optJSONArray("profile")?.let { p ->
                val step = src.optDouble("step", 0.02); var best = -1; var top = 0.0
                for (i in 5 until p.length()) if (p.optDouble(i) > top) { top = p.optDouble(i); best = i }
                if (best < 0) null else r2(best * step)
            }
            else -> null
        }
    }

    private fun device(d: JSONObject, track: String?): JSONObject {
        val rssi = d.optInt("rssi", -100)
        val metres = r1(10.0.pow((-59.0 - rssi) / 20.0).coerceIn(0.1, 60.0))
        val o = JSONObject().put("address", d.optString("address")).put("name", d.optString("name").ifEmpty { d.optString("address") })
            .put("rssi", rssi).put("metres", metres).put("near", ((rssi + 100) / 60.0).coerceIn(0.0, 1.0).let(::r2))
        if (track != null) {
            val m = memory.getOrPut(track) { ArrayDeque() }
            val before = if (m.isEmpty()) rssi.toDouble() else m.average()
            m.addLast(rssi.toDouble()); while (m.size > 8) m.removeFirst()
            o.put("warmer", when { rssi > before + 2 -> "Warmer"; rssi < before - 2 -> "Colder"; else -> "Steady" })
        }
        return o
    }

    private fun hz(name: String, s: JSONArray): Double? {
        if (s.length() < 8) return crossings[name]
        val t0 = s.getJSONArray(0).optDouble(0); val t1 = s.getJSONArray(s.length() - 1).optDouble(0)
        var n = 0
        for (i in 1 until s.length()) {
            val a = s.getJSONArray(i - 1).optDouble(3); val b = s.getJSONArray(i).optDouble(3)
            if ((a < 0) != (b < 0) && abs(a - b) > 0.02) n++
        }
        val secs = (t1 - t0) / 1000
        return if (secs <= 0) crossings[name] else r1(n / 2.0 / secs).also { crossings[name] = it }
    }

    companion object {
        fun r1(v: Double) = Math.round(v * 10) / 10.0
        fun r2(v: Double) = Math.round(v * 100) / 100.0
        fun len(v: DoubleArray) = sqrt(v.sumOf { it * it })

        // Tilt-compensated heading: east = magnet x gravity, north = gravity x east.
        fun heading(m: DoubleArray, g: DoubleArray): Int {
            val ex = m[1] * g[2] - m[2] * g[1]; val ey = m[2] * g[0] - m[0] * g[2]; val ez = m[0] * g[1] - m[1] * g[0]
            val ny = g[2] * ex - g[0] * ez
            val e = sqrt(ex * ex + ey * ey + ez * ez); val gl = len(g)
            if (e < 1e-6 || gl < 1e-6) return 0
            val d = Math.toDegrees(atan2(ey / e, ny / (e * gl)))
            return ((d + 360) % 360).roundToInt()
        }

        private val NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        fun note(hz: Double): String? {
            if (hz < 20) return null
            val n = (12 * log2(hz / 440.0)).roundToInt() + 57
            return NAMES[((n % 12) + 12) % 12] + (n / 12)
        }

        fun path(o: Any?, p: String): Any? {
            var cur = o
            for (k in p.trim('/').split('/').filter { it.isNotEmpty() }) cur = when (cur) {
                is JSONObject -> cur.opt(k)
                is JSONArray -> k.toIntOrNull()?.let { cur.opt(it) }
                else -> null
            }
            return cur
        }

        // A value or { "path": "/state/x" } read from values (/v) or state (/state).
        fun resolve(v: Any?, values: JSONObject, state: JSONObject): Any? =
            if (v is JSONObject && v.has("path")) path(JSONObject().put("v", values).put("state", state), v.getString("path")) else v
    }
}
