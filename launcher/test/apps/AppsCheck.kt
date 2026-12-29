package casa.cassidy.boldly

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.system.exitProcess

// Each example app, put together the way AppView reads it: app.cue, then
// live.cue, values.cue and screens/*.cue beside it. Every part a screen
// names is there, every source it uses is in live, every value is made
// from a source that exists, and every "go" goes to a screen.
private fun strings(v: Any?): List<String> = when (v) {
    is String -> listOf(v)
    is JSONObject -> v.keys().asSequence().flatMap { strings(v.get(it)) }.toList()
    is JSONArray -> (0 until v.length()).flatMap { strings(v.get(it)) }
    else -> emptyList()
}

fun main(args: Array<String>) {
    var bad = 0
    fun fail(what: String) { println("FAIL $what"); bad++ }
    File(args[0]).listFiles()!!.filter { it.isDirectory }.sortedBy { it.name }.forEach { d ->
        val n = d.name
        fun read(f: File): JSONObject = runCatching { Cue.parse(f.readText()) }.getOrElse { fail("$n/${f.name}: ${it.message}"); JSONObject() }
        val spec = read(File(d, "app.cue"))
        File(d, "live.cue").takeIf { it.exists() }?.let { spec.put("live", read(it)) }
        File(d, "values.cue").takeIf { it.exists() }?.let { spec.put("values", read(it)) }
        val screens = spec.optJSONObject("screens") ?: JSONObject()
        File(d, "screens").listFiles()?.filter { it.name.endsWith(".cue") }?.forEach { screens.put(it.nameWithoutExtension, read(it)) }
        val live = spec.optJSONObject("live") ?: JSONObject()
        val values = spec.optJSONObject("values") ?: JSONObject()
        if (!screens.has(spec.optString("start"))) fail("$n: start screen ${spec.optString("start")} is missing")
        values.keys().forEach { k ->
            val v = values.getJSONObject(k)
            if (v.has("from") && v.getString("from").split('|').none(live::has)) fail("$n: value $k is from ${v.getString("from")}, not a source")
        }
        screens.keys().forEach { s ->
            val sc = screens.getJSONObject(s)
            sc.optJSONArray("uses")?.let { u -> for (i in 0 until u.length()) if (!live.has(u.getString(i))) fail("$n/$s: uses ${u.getString(i)}, not in live") }
            val views = sc.optJSONArray("tabs")?.let { t -> (0 until t.length()).map { t.getJSONObject(it).getJSONObject("view") } } ?: listOfNotNull(sc.optJSONObject("view"))
            views.forEach { v ->
                val parts = v.getJSONArray("components").let { c -> (0 until c.length()).map { c.getJSONObject(it) } }
                val ids = parts.map { it.getString("id") }.toSet()
                if (v.getString("root") !in ids) fail("$n/$s: no root part")
                parts.forEach { p ->
                    val id = p.getString("id")
                    when (val c = p.opt("children")) {
                        is JSONArray -> for (i in 0 until c.length()) if (c.getString(i) !in ids) fail("$n/$s: $id names ${c.getString(i)}, not a part")
                        is JSONObject -> if (c.getString("componentId") !in ids) fail("$n/$s: $id repeats ${c.getString("componentId")}, not a part")
                    }
                    p.optJSONObject("action")?.optJSONObject("event")?.let { e ->
                        val ctx = e.optJSONObject("context") ?: JSONObject()
                        if (e.optString("name") == "go" && !screens.has(ctx.optString("screen"))) fail("$n/$s: $id goes to ${ctx.optString("screen")}, not a screen")
                        if (e.optString("name") == "set" && ctx.has("then") && !screens.has(ctx.optString("then"))) fail("$n/$s: $id then goes to ${ctx.optString("then")}, not a screen")
                    }
                    strings(p).flatMap { Regex("^/v/([A-Za-z0-9_]+)|\\{/v/([A-Za-z0-9_]+)").findAll(it).map { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } } }
                        .forEach { v -> if (!values.has(v)) fail("$n/$s: $id shows /v/$v, not a value") }
                }
            }
        }
        println("ok   $n (${screens.length()} screens)")
    }
    if (bad > 0) { println("$bad failed"); exitProcess(1) }
    println("all passed")
}
