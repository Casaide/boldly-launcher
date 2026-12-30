package casa.cassidy.boldly

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Places for "when you arrive" and "when you leave": a name, known by its
// Wi-Fi (the moment you join, no extra battery) or by a pin with a radius
// (Android's own proximity alerts, no Google services needed; in the
// background Android looks only a few times an hour, so it can be late).
// Kept on the phone only (filesDir/places.json), never in the synced folder.
// Both ways need location all the time, so the Play build has no places.
object Places {
    const val NEAR = "casa.cassidy.boldly.PLACE"
    const val RADIUS = 150f

    class Place(val name: String, val wifi: List<String>, val lat: Double?, val lon: Double?, val radius: Float) {
        fun json() = JSONObject().put("name", name).put("wifi", JSONArray(wifi)).apply {
            if (lat != null && lon != null) { put("lat", lat); put("lon", lon); put("radius", radius.toDouble()) }
        }
        val how get() = if (wifi.isNotEmpty()) "By its Wi-Fi, ${wifi.joinToString(", ")}" else "By where it is, about ${radius.toInt()} m around"
    }

    private fun file(c: Context) = File(c.filesDir, "places.json")

    fun on(c: Context) = !c.resources.getBoolean(R.bool.play)

    @Synchronized fun list(c: Context): List<Place> = runCatching {
        val a = JSONArray(file(c).readText())
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            val w = o.optJSONArray("wifi") ?: JSONArray()
            Place(o.optString("name"), (0 until w.length()).map { w.getString(it) },
                if (o.has("lat")) o.getDouble("lat") else null, if (o.has("lon")) o.getDouble("lon") else null,
                o.optDouble("radius", RADIUS.toDouble()).toFloat())
        }
    }.getOrDefault(emptyList())

    @Synchronized fun save(c: Context, p: Place) {
        val all = list(c).filter { !it.name.equals(p.name, ignoreCase = true) } + p
        val tmp = File(c.filesDir, ".places.tmp"); tmp.writeText(JSONArray(all.map { it.json() }).toString()); tmp.renameTo(file(c))
        watch(c)
    }

    @Synchronized fun remove(c: Context, name: String) {
        val all = list(c).filter { it.name != name }
        file(c).writeText(JSONArray(all.map { it.json() }).toString())
        watch(c)
    }

    // Whether Android lets Boldly know places while it's in the background.
    fun allowed(c: Context) = on(c) &&
        c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
        c.checkSelfPermission("android.permission.ACCESS_BACKGROUND_LOCATION") == PackageManager.PERMISSION_GRANTED

    // Joined or left a Wi-Fi: arriving at or leaving a place known by it.
    fun wifi(c: Context, name: String, joined: Boolean) {
        if (!on(c) || name.isEmpty()) return
        list(c).filter { p -> p.wifi.any { it == name } }.forEach { p -> arrive(c, p.name, joined) }
    }

    // A place's proximity alert went off.
    fun near(c: Context, i: Intent) {
        val name = i.getStringExtra("place") ?: return
        arrive(c, name, i.getBooleanExtra(LocationManager.KEY_PROXIMITY_ENTERING, true))
    }

    // Said once per change: Wi-Fi and a pin for the same place don't both fire.
    private fun arrive(c: Context, name: String, entering: Boolean) {
        val p = c.getSharedPreferences("boldly-places", Context.MODE_PRIVATE)
        if (p.getBoolean("in/$name", false) == entering) return
        p.edit().putBoolean("in/$name", entering).apply()
        Starts.fire(c, if (entering) "place.arrived" else "place.left", JSONObject().put("place", name))
    }

    // Books a proximity alert for each pinned place (and takes old ones off).
    @SuppressLint("MissingPermission")
    fun watch(c: Context) {
        if (!allowed(c)) return
        val lm = c.getSystemService(LocationManager::class.java) ?: return
        val prefs = c.getSharedPreferences("boldly-places", Context.MODE_PRIVATE)
        prefs.getStringSet("pinned", emptySet())!!.forEach { lm.removeProximityAlert(pending(c, it)) }
        val pinned = list(c).filter { it.lat != null && it.lon != null && it.wifi.isEmpty() }
        pinned.forEach { runCatching { lm.addProximityAlert(it.lat!!, it.lon!!, it.radius, -1, pending(c, it.name)) } }
        prefs.edit().putStringSet("pinned", pinned.map { it.name }.toSet()).apply()
    }

    private fun pending(c: Context, name: String) = PendingIntent.getBroadcast(c, ("place:$name").hashCode(),
        Intent(c, StartsReceiver::class.java).setAction(NEAR).putExtra("place", name),
        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}
