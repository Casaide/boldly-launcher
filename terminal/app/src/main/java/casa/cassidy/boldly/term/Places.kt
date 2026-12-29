package casa.cassidy.boldly.term

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A computer Terminal can open: kind is "mac" or "pi". hostKey is its trusted fingerprint. */
data class Place(val id: String, val kind: String, val name: String, val host: String, val port: Int, val user: String, val hostKey: String) {
    val colour get() = if (kind == "mac") 0xFF7B5CE6.toInt() else 0xFFD6336C.toInt()
    val glyph get() = if (kind == "mac") R.drawable.g_mac else R.drawable.g_pi
    fun json() = JSONObject().put("id", id).put("kind", kind).put("name", name).put("host", host).put("port", port).put("user", user).put("hostKey", hostKey)
    companion object {
        fun of(o: JSONObject) = Place(o.getString("id"), o.optString("kind", "mac"), o.optString("name"), o.getString("host"), o.optInt("port", 22), o.getString("user"), o.optString("hostKey"))
    }
}

/** The places someone has set up, kept in the app's own preferences. */
object Places {
    private fun prefs(c: Context) = c.getSharedPreferences("places", Context.MODE_PRIVATE)
    fun all(c: Context): List<Place> = JSONArray(prefs(c).getString("list", "[]")).let { a -> (0 until a.length()).map { Place.of(a.getJSONObject(it)) } }
    fun get(c: Context, id: String) = all(c).firstOrNull { it.id == id }
    fun put(c: Context, p: Place) {
        val list = all(c).filter { it.id != p.id } + p
        prefs(c).edit().putString("list", JSONArray(list.map { it.json() }).toString()).commit()
        Tail.writeCommands(c)
    }
    fun rename(c: Context, id: String, name: String) { get(c, id)?.let { put(c, it.copy(name = name)) } }
    fun remove(c: Context, id: String) {
        prefs(c).edit().putString("list", JSONArray(all(c).filter { it.id != id }.map { it.json() }).toString()).commit()
        Tail.writeCommands(c)
    }
    fun byWord(c: Context, w: String) = all(c).firstOrNull { Tail.word(it.name) == w }
}
