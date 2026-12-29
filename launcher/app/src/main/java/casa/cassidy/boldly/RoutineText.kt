package casa.cassidy.boldly

import org.json.JSONObject

// Routines as people see, type and share them: Subroutine's one syntax.
// Files keep the stored form (CUE), and a routine written as JSON or CUE
// still reads.
object RoutineText {
    // The routine file shown in the syntax, laid out on lines.
    fun show(cat: Syntax.Catalog, file: String): String =
        runCatching { Syntax.lines(Syntax.print(cat, Syntax.Draft.of(Cue.loose(file)))) }.getOrDefault(file)

    // One routine's steps in the syntax, on one line (Put together, notes).
    fun line(cat: Syntax.Catalog, r: JSONObject): String = Syntax.print(cat, Syntax.Draft.of(r))

    // Written text back as a routine: the syntax, or CUE/JSON as before.
    // What the old file had besides its steps (a glyph, say) is kept.
    fun read(cat: Syntax.Catalog, text: String, name: String, old: JSONObject? = null): JSONObject {
        val t = text.trim()
        if (stored(t)) return Cue.loose(text)
        val d = Syntax.parse(cat, text)
        if (d.title.isEmpty()) d.title = old?.optString("title").orEmpty()
        val r = d.routine(name)
        old?.optJSONObject("params")?.let { op -> r.getJSONObject("params").let { np -> np.keys().asSequence().toList().forEach { k -> if (op.has(k)) np.put(k, op.get(k)) } } }
        old?.keys()?.forEach { k -> if (k !in setOf("name", "title", "start", "on", "item", "params", "steps")) r.put(k, old.get(k)) }
        return r
    }

    // CUE or JSON, not the syntax: braces first, or a "steps:" field.
    fun stored(t: String) = t.startsWith("{") || Regex("(?m)^\\s*\"?steps\"?\\s*:").containsMatchIn(t)
}
