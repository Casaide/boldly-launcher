package casa.cassidy.boldly

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Routine files round-trip: what Put together saves (a comment, then JSON in
// braces) reads back the same, every shipped example reads, and CUE's own
// bare form reads. A routine Boldly saved once crashed home because it
// couldn't read it back; this keeps that from coming back.
fun main(args: Array<String>) {
    var bad = 0
    fun check(what: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + what); if (!ok) bad++ }
    val steps = JSONArray().put(JSONObject().put("call", "torch.on").put("with", JSONObject()).put("title", "Turn the torch on"))
        .put(JSONObject().put("if", JSONObject().put("value", "\$b.level").put("op", "<").put("than", 20)).put("then", JSONArray().put(JSONObject().put("call", "volume.set").put("with", JSONObject().put("level", 30)))))
    val saved = JSONObject().put("name", "turn-the-torch-on").put("title", "Turn the torch on / \"quoted\"").put("params", JSONObject()).put("steps", steps)
    val file = "// Made on the phone with Boldly's Put together.\n" + Cue.write(saved)
    val back = runCatching { Cue.parse(file) }
    check("saved routine reads back", back.getOrNull()?.similar(saved) == true)
    check("bare CUE reads", runCatching { Cue.parse("name: \"x\"\ntitle: \"X\"\nsteps: [{call: \"torch.off\"}]").getJSONArray("steps").length() == 1 }.getOrDefault(false))
    check("a broken file is an error, not a crash elsewhere", runCatching { Cue.parse("{ name: ") }.isFailure)
    // A plugin's manifest, as a script prints it: types come back as text.
    val m = runCatching { Cue.loose("""name: "radios", version: "0.1.0"
entities: radio: {label: "name"}
verbs: {
	"radio.scan": {title: "Radios", tier: "read", shape: "list", items: "devices", params: {}}
	"volume.set": {title: "Set volume", tier: "act", params: {level: int & >=0 & <=100, label?: string | *""}}
	"list.where": {title: "Where", tier: "read", params: {in: [...], op: ">" | "<" | "=", value: _}} // the last
}""") }
    val vs = m.getOrNull()?.optJSONObject("verbs")
    check("a manifest reads loosely: " + (m.exceptionOrNull()?.message ?: vs?.optJSONObject("list.where").toString() + m.getOrNull()?.optJSONObject("entities")),
        vs?.optJSONObject("volume.set")?.optJSONObject("params")?.optString("level") == "int & >=0 & <=100" && vs.optJSONObject("list.where")?.optJSONObject("params")?.optString("op") == "\">\" | \"<\" | \"=\"" && vs.optJSONObject("list.where")?.optJSONObject("params")?.optString("in") == "[...]" && m.getOrNull()?.optJSONObject("entities")?.optJSONObject("radio")?.optString("label") == "name")
    File(args[0]).listFiles { f -> f.name.endsWith(".cue") }!!.sorted().forEach { f ->
        check("example ${f.name}", runCatching { Cue.parse(f.readText()).getJSONArray("steps").length() > 0 }.getOrDefault(false))
    }
    if (bad > 0) System.exit(1)
}
