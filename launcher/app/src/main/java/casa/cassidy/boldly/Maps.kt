package casa.cassidy.boldly

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

// Places, nearby searches and directions, handed to the person's map app
// for now. Boldly itself sends nothing anywhere: it builds the link each
// app takes and opens it. The verbs (maps.show, maps.search,
// maps.directions) say what the person wants, never which app or link, so
// Boldly's own map view can answer them later without changing a routine.
//
// The default map app is maps.cue's "default" (a package) when that app
// is on the phone, else the app Android opens geo: links with, else the
// first known one installed.
class Maps(private val context: Context) {
    // What a destination is: a point, words (an address, a calendar
    // event's "where"), or both.
    class Where(val lat: Double? = null, val lon: Double? = null, val text: String = "", val name: String = "") {
        val point get() = lat != null && lon != null && !lat.isNaN() && !lon.isNaN()
        val label get() = name.ifEmpty { text.ifEmpty { if (point) "%.5f, %.5f".format(Locale.ROOT, lat, lon) else "" } }
        val ll get() = "%.6f,%.6f".format(Locale.ROOT, lat, lon)

        companion object {
            // {lat, lon, name} or {to: "address" | "42.1,23.4"}, as the verbs take them.
            fun of(p: JSONObject): Where {
                val to = p.optString("to").trim()
                val lat = p.optDouble("lat", p.optDouble("latitude", Double.NaN))
                val lon = p.optDouble("lon", p.optDouble("longitude", Double.NaN))
                if (!lat.isNaN() && !lon.isNaN()) return Where(lat, lon, to, p.optString("name"))
                LL.matchEntire(to)?.let { m -> return Where(m.groupValues[1].toDouble(), m.groupValues[2].toDouble(), "", p.optString("name")) }
                return Where(text = to, name = p.optString("name"))
            }
            private val LL = Regex("""\s*(-?\d{1,2}(?:\.\d+)?)\s*,\s*(-?\d{1,3}(?:\.\d+)?)\s*""")
        }
    }

    class MapApp(val pkg: String, val name: String, val kind: String)

    // How a hand-off went, said plainly: never "Done" when it only showed the place.
    class Opened(val app: MapApp, val how: String, val note: String = "")

    private val folder get() = Folder(context)
    private val pm get() = context.packageManager

    private fun read(): JSONObject = runCatching { Cue.parse(folder.file("maps").readText()) }.getOrDefault(JSONObject())

    // Every app on the phone that opens places: the known ones first.
    fun here(): List<MapApp> {
        val known = KNOWN.mapNotNull { (pkg, k) -> label(pkg)?.let { MapApp(pkg, it, k) } }
        val others = pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")), 0)
            .map { it.activityInfo.packageName }.distinct()
            .filter { p -> p != context.packageName && known.none { it.pkg == p } }
            .mapNotNull { p -> label(p)?.let { MapApp(p, it, "geo") } }
        return known + others
    }

    private fun label(pkg: String) = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    // True once the person picked, or when there is nothing to pick between.
    val settled get() = read().optString("default").let { d -> here().let { h -> h.size < 2 || h.any { it.pkg == d } || system() != null } }

    private fun system(): String? = pm.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")), PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo?.packageName?.takeIf { it != "android" && !it.contains("resolver") && label(it) != null }

    fun default(): MapApp? {
        val h = here()
        val d = read().optString("default")
        return h.firstOrNull { it.pkg == d } ?: system()?.let { s -> h.firstOrNull { it.pkg == s } } ?: h.firstOrNull()
    }

    fun app(pkg: String?): MapApp? = if (pkg.isNullOrEmpty() || pkg == "@maps") default() else here().firstOrNull { it.pkg == pkg || it.name.equals(pkg, true) }

    // Writes the choice into maps.cue, keeping everything else in it.
    fun choose(pkg: String) = folder.write("maps", read().put("default", pkg))

    // ---- The hand-offs ------------------------------------------------------

    fun show(w: Where, pkg: String? = null): Opened {
        val a = need(pkg)
        val u = when (a.kind) {
            "magicearth" -> if (w.point) "magicearth://?show_on_map&lat=${w.ll.substringBefore(',')}&lon=${w.ll.substringAfter(',')}" + (if (w.name.isNotEmpty()) "&name=${enc(w.name)}" else "") else "magicearth://?q=${enc(w.text)}"
            "waze" -> if (w.point) "https://waze.com/ul?ll=${enc(w.ll)}" else "https://waze.com/ul?q=${enc(w.text)}"
            else -> geo(w)
        }
        open(a, u, geo(w))
        return Opened(a, "place")
    }

    // Searches near where the phone is (or near `near`, when given).
    fun search(what: String, near: Where? = null, pkg: String? = null): Opened {
        if (what.isBlank()) throw Problem("Search for what?")
        val a = need(pkg)
        val at = near?.takeIf { it.point }
        val u = when (a.kind) {
            "organic" -> "om://search?query=${enc(what)}" + (at?.let { "&cll=${it.ll}" } ?: "") + "&map"
            "magicearth" -> "magicearth://?q=${enc(what)}"
            "waze" -> "https://waze.com/ul?q=${enc(what)}"
            else -> "geo:${at?.ll ?: "0,0"}?q=${enc(what)}"
        }
        open(a, u, "geo:${at?.ll ?: "0,0"}?q=${enc(what)}")
        return Opened(a, "search")
    }

    // Directions from where the phone is. by: drive, walk, cycle, transit.
    // `from` is only needed by apps that can't start from "here" themselves.
    fun directions(w: Where, by: String, pkg: String? = null, from: () -> Where? = { null }): Opened {
        if (!w.point && w.text.isBlank()) throw Problem("Directions to where?")
        val mode = by.ifEmpty { "drive" }.lowercase().let { BY[it] ?: it }
        if (mode !in MODES) throw Problem("Directions by $by? Say drive, walk, cycle or transit")
        var a = need(pkg)
        // Waze only drives: for anything else take the next app that does it.
        if (a.kind == "waze" && mode != "drive") here().firstOrNull { it.kind != "waze" && it.kind != "geo" }?.let { a = it }
        when (a.kind) {
            "google" -> {
                val dest = if (w.point) w.ll else w.text
                return route(a, if (mode == "transit") open(a, "https://www.google.com/maps/dir/?api=1&destination=${enc(dest)}&travelmode=transit", geo(w))
                    else open(a, "google.navigation:q=${enc(dest)}&mode=${mapOf("drive" to "d", "walk" to "w", "cycle" to "b")[mode]}", geo(w)))
            }
            "osmand" -> {
                val profile = mapOf("drive" to "car", "walk" to "pedestrian", "cycle" to "bicycle", "transit" to "public_transport")[mode]
                return route(a, if (w.point) open(a, "osmand.api://navigate?dest_lat=${w.ll.substringBefore(',')}&dest_lon=${w.ll.substringAfter(',')}&dest_name=${enc(w.label)}&profile=$profile&force=true", geo(w))
                    else open(a, "osmand.api://navigate_search?dest_search_query=${enc(w.text)}&profile=$profile&force=true", geo(w)))
            }
            "organic" -> {
                val start = if (w.point) runCatching { from() }.getOrNull()?.takeIf { it.point } else null
                if (w.point && start != null) {
                    val type = mapOf("drive" to "vehicle", "walk" to "pedestrian", "cycle" to "bicycle", "transit" to "transit")[mode]
                    return route(a, open(a, "om://route?sll=${start.ll}&saddr=${enc("Here")}&dll=${w.ll}&daddr=${enc(w.label)}&type=$type", geo(w)))
                }
                open(a, if (w.point) geo(w) else "om://search?query=${enc(w.text)}&map", geo(w))
                return Opened(a, "place", "Tap Route in ${a.name} to set off")
            }
            "magicearth" -> {
                // Magic Earth picks how you travel itself.
                if (w.point) return route(a, open(a, "magicearth://?get_directions&lat=${w.ll.substringBefore(',')}&lon=${w.ll.substringAfter(',')}", geo(w)), if (mode != "drive") "Pick ${NAMES[mode]} in ${a.name}" else "")
                open(a, "magicearth://?q=${enc(w.text)}", geo(w))
                return Opened(a, "place", "Tap Directions in ${a.name} to set off")
            }
            "waze" -> {
                return route(a, open(a, if (w.point) "https://waze.com/ul?ll=${enc(w.ll)}&navigate=yes" else "https://waze.com/ul?q=${enc(w.text)}&navigate=yes", geo(w)), if (mode != "drive") "${a.name} only drives" else "")
            }
            else -> {
                // Any other map app: Google's navigation link if it takes it, else just the place.
                val nav = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${enc(if (w.point) w.ll else w.text)}")).setPackage(a.pkg)
                if (pm.resolveActivity(nav, 0) != null) { start(nav); return Opened(a, "directions") }
                open(a, geo(w))
                return Opened(a, "place", "Start directions in ${a.name}")
            }
        }
    }

    private fun need(pkg: String?) = app(pkg) ?: throw Problem(if (pkg.isNullOrEmpty()) "No map app on this phone. Organic Maps or OsmAnd work without Google." else "$pkg isn't on this phone")

    private fun geo(w: Where) = if (w.point) "geo:${w.ll}?q=${w.ll}" + (if (w.name.isNotEmpty()) "(${enc(w.name)})" else "") else "geo:0,0?q=${enc(w.text)}"

    // An app too old for its own link gets the plain geo: one instead.
    // True when the app took its own link, false when it only got the place.
    private fun open(a: MapApp, u: String, plain: String = u): Boolean {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(u)).setPackage(a.pkg)
        if (pm.resolveActivity(i, 0) != null) { start(i); return true }
        val g = Intent(Intent.ACTION_VIEW, Uri.parse(plain)).setPackage(a.pkg)
        if (plain != u && pm.resolveActivity(g, 0) != null) { start(g); return false }
        throw Problem("${a.name} didn't take that link")
    }

    private fun route(a: MapApp, took: Boolean, note: String = "") = if (took) Opened(a, "directions", note) else Opened(a, "place", "Start directions in ${a.name}")

    private fun start(i: Intent) = context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun enc(s: String) = Uri.encode(s)

    fun json(a: MapApp, d: MapApp?) = JSONObject().put("id", a.pkg).put("name", a.name).put("default", a.pkg == d?.pkg)
        .put("does", JSONArray(DOES[a.kind] ?: DOES.getValue("geo")))

    companion object {
        // Map apps whose own links Boldly knows, by package. Anything else that
        // opens geo: links still works, for places and searches.
        val KNOWN = linkedMapOf(
            "app.organicmaps" to "organic", "app.organicmaps.web" to "organic",
            "net.osmand.plus" to "osmand", "net.osmand" to "osmand",
            "com.generalmagic.magicearth" to "magicearth",
            "com.google.android.apps.maps" to "google",
            "com.waze" to "waze",
        )
        // Where the phone is now, through location.get (it asks for the permission).
        fun here(verbs: List<Verb>): Where? = verbs.firstOrNull { it.name == "location.get" }
            ?.let { v -> v.run(JSONObject().put("precise", false).put("seconds", 8)) as? JSONObject }
            ?.optJSONObject("place")?.let { Where.of(it) }

        val MODES = listOf("drive", "walk", "cycle", "transit")
        val NAMES = mapOf("drive" to "driving", "walk" to "walking", "cycle" to "cycling", "transit" to "public transport")
        private val BY = mapOf("car" to "drive", "driving" to "drive", "foot" to "walk", "walking" to "walk", "bike" to "cycle", "bicycle" to "cycle",
            "cycling" to "cycle", "bus" to "transit", "train" to "transit", "public" to "transit", "public transport" to "transit")
        private val DOES = mapOf(
            "organic" to listOf("show", "search", "drive", "walk", "cycle", "transit"),
            "osmand" to listOf("show", "search", "drive", "walk", "cycle", "transit"),
            "google" to listOf("show", "search", "drive", "walk", "cycle", "transit"),
            "magicearth" to listOf("show", "search", "directions"),
            "waze" to listOf("show", "search", "drive"),
            "geo" to listOf("show", "search"),
        )
    }

    // ---- As capabilities ---------------------------------------------------

    private val toParams = mapOf("to?" to "string", "lat?" to "number", "lon?" to "number", "name?" to "string", "app?" to "string")

    private fun said(o: Opened, what: String) = JSONObject().put("opened", o.app.name).put("app", o.app.pkg).put("how", o.how)
        .put("said", (if (o.how == "directions") "Directions $what in ${o.app.name}" else if (o.how == "search") "Searching $what in ${o.app.name}" else "Showing $what in ${o.app.name}") + (if (o.note.isNotEmpty()) ". ${o.note}" else ""))

    // `locate` finds where the phone is, for the apps that need a start.
    fun verbs(locate: () -> Where?): List<Verb> = listOf(
        Verb("maps.show", "Show on a map", "act", "place", "Shows a place or an address in your map app",
            toParams, would = { "Show ${Where.of(it).label} on a map" }, show = "fields") { p ->
            val w = Where.of(p); if (!w.point && w.text.isBlank()) throw Problem("Show where?")
            said(show(w, p.optString("app")), w.label)
        },
        Verb("maps.search", "Search nearby", "act", "place", "Searches near you in your map app: cafés, a pharmacy, fuel",
            mapOf("what" to "string & !=\"\"", "app?" to "string"), would = { "Search for ${it.optString("what")} nearby" }, show = "fields") { p ->
            said(search(p.optString("what"), null, p.optString("app")), "for ${p.optString("what")}")
        },
        Verb("maps.directions", "Directions", "act", "place", "Directions from where you are, in your map app",
            toParams + ("by?" to "\"drive\" | \"walk\" | \"cycle\" | \"transit\" | *\"drive\""),
            would = { "Directions to ${Where.of(it).label}" + (it.optString("by").takeIf { b -> b.isNotEmpty() && b != "drive" }?.let { b -> " by ${NAMES[b] ?: b}" } ?: "") },
            show = "fields") { p ->
            val w = Where.of(p)
            said(directions(w, p.optString("by"), p.optString("app"), locate), "to ${w.label}")
        },
        Verb("maps.apps", "Map apps", "read", "place", "The map apps on this phone, which one Boldly uses, and what each can do") {
            val d = default()
            JSONObject().put("apps", JSONArray(here().map { json(it, d) }))
        },
        Verb("maps.use", "Use a map app", "act", "place", "Makes one map app the one Boldly opens", mapOf("app" to "string & !=\"\""),
            would = { "Use ${app(it.optString("app"))?.name ?: it.optString("app")} for maps" }) { p ->
            val a = here().firstOrNull { it.pkg == p.optString("app") || it.name.equals(p.optString("app"), true) } ?: throw Problem("${p.optString("app")} isn't a map app on this phone")
            choose(a.pkg); JSONObject().put("default", a.name).put("said", "${a.name} opens your maps")
        },
    )
}
