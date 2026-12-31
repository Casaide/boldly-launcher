package casa.cassidy.boldly

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Every file Boldly ships, read as it is and written back as plain CUE:
// both read to the same thing, comments stay where they were, and the CUE
// goes to out/ so check.sh can ask the real cue tool about it.
fun main(args: Array<String>) {
    val assets = File(args[0])
    val out = File(args[1])
    var bad = 0
    var good = 0
    fun check(what: String, ok: Boolean, detail: () -> String = { "" }) { if (ok) good++ else { bad++; println("FAIL $what ${detail()}") } }
    fun same(a: Any?, b: Any?): Boolean = when {
        a is JSONObject && b is JSONObject -> a.keySet() == b.keySet() && a.keySet().all { same(a.opt(it), b.opt(it)) }
        a is JSONArray && b is JSONArray -> a.length() == b.length() && (0 until a.length()).all { same(a.opt(it), b.opt(it)) }
        a is Number && b is Number -> a.toDouble() == b.toDouble()
        else -> a == b
    }
    assets.walkTopDown().filter { it.isFile && (it.extension == "json" || it.extension == "cue") }.sortedBy { it.path }.forEach { f ->
        val rel = f.relativeTo(assets).path
        val text = f.readText()
        // Routines and plugins may declare params types (number, string...): read loosely, as Engine and Plugins do.
        val routine = "/routines/" in "/$rel" || ("/plugins/" in "/$rel" && f.name == "plugin.cue")
        val first = runCatching { if (routine) Cue.loose(text) else Cue.parse(text) }
        check("$rel reads", first.isSuccess) { first.exceptionOrNull()?.message.orEmpty() }
        val o = first.getOrNull() ?: return@forEach
        val notes = Cue.notes(text)
        val cue = Cue.write(o, notes)
        val back = runCatching { if (routine) Cue.loose(cue) else Cue.parse(cue) }
        check("$rel as CUE reads the same", back.getOrNull()?.let { same(it, o) } == true) { back.exceptionOrNull()?.message ?: "\n$cue" }
        val kept = text.lines().map { it.trim() }.filter { it.startsWith("//") }
        check("$rel keeps its ${kept.size} comment lines", kept.all { c -> cue.contains(c) }) { "\n$cue" }
        if (routine) return@forEach // types aren't plain values: the cue tool can't export them
        File(out, rel.removeSuffix(".json").removeSuffix(".cue") + ".cue").apply { parentFile.mkdirs(); writeText(cue) }
        File(out, rel.removeSuffix(".json").removeSuffix(".cue") + ".want.json").writeText(o.toString())
    }
    // A save Boldly makes itself (a drag) keeps the person's comments with
    // their fields, even when the items move.
    val mine = """// My home
items: [
	// the camera first
	{app: "org.camera"},
	"com.music", // music
	{folder: "Talk", apps: ["a.b", "c.d"]},
]
// every app I want on the first page
size: [4, 5]
"""
    val o = Cue.parse(mine)
    val items = o.getJSONArray("items")
    o.put("items", JSONArray().put(items.get(2)).put(items.get(1)).put(items.get(0)))
    val saved = Cue.write(o, Cue.notes(mine))
    check("a drag keeps comments with their items", saved.contains("// the camera first\n\t{app: \"org.camera\"}") && saved.contains("\"com.music\",  // music") && saved.contains("// My home\nitems:") && saved.contains("// every app I want on the first page\nsize:")) { "\n$saved" }
    check("keys that CUE keeps for itself are quoted", Cue.write(JSONObject().put("if", 1).put("a-b", 2).put("_x", 3).put("ok", 4)).let { it.contains("\"if\": 1") && it.contains("\"a-b\": 2") && it.contains("\"_x\": 3") && it.contains("ok: 4") })
    File(out, "drag.cue").writeText(saved)
    println("$good ok, $bad failed")
    if (bad > 0) System.exit(1)
}
