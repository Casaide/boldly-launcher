package casa.cassidy.boldly

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Boldly's Syntax.kt against cases made by Subroutine's own syntax package
// (gen.go.txt): the same lines print, the same text reads to the same steps
// (or the same error), and the same parts get the same colours.
fun main(args: Array<String>) {
    val cases = JSONObject(File(args[0]).readText())
    val verbs = cases.getJSONObject("verbs")
    val cat = Syntax.Catalog { name ->
        verbs.optJSONObject(name)?.let { v ->
            Syntax.Verb(v.getString("tier"), v.optString("items"), v.optBoolean("value"),
                v.getJSONArray("params").let { ps -> (0 until ps.length()).map { ps.getJSONObject(it) }.map { Syntax.Param(it.getString("name"), it.optBoolean("optional"), it.getString("type")) } })
        }
    }
    var bad = 0
    var good = 0
    fun check(what: String, ok: Boolean, detail: () -> String) {
        if (ok) good++ else { bad++; println("FAIL $what\n     ${detail()}") }
    }
    fun draft(o: JSONObject) = Syntax.Draft(o.optString("title"), o.optString("every"), o.optString("on"), o.optString("item"),
        o.optJSONArray("params")?.let { p -> (0 until p.length()).map { p.getString(it) }.toMutableList() } ?: ArrayList(), o.getJSONArray("steps"), o.optString("when"), o.optString("as"), o.optString("at"), o.optString("days"))
    fun json(d: Syntax.Draft) = JSONObject().apply {
        if (d.title.isNotEmpty()) put("title", d.title); if (d.every.isNotEmpty()) put("every", d.every)
        if (d.on.isNotEmpty()) put("on", d.on); if (d.item.isNotEmpty()) put("item", d.item)
        if (d.params.isNotEmpty()) put("params", JSONArray(d.params)); put("steps", d.steps)
        if (d.`when`.isNotEmpty()) put("when", d.`when`); if (d.whenAs.isNotEmpty()) put("as", d.whenAs)
        if (d.at.isNotEmpty()) put("at", d.at); if (d.days.isNotEmpty()) put("days", d.days)
    }
    fun same(a: Any?, b: Any?): Boolean = when {
        a is JSONObject && b is JSONObject -> a.keySet() == b.keySet() && a.keySet().all { same(a.opt(it), b.opt(it)) }
        a is JSONArray && b is JSONArray -> a.length() == b.length() && (0 until a.length()).all { same(a.opt(it), b.opt(it)) }
        a is Number && b is Number -> a.toDouble() == b.toDouble()
        else -> a == b || (a == null || a == JSONObject.NULL) && (b == null || b == JSONObject.NULL)
    }
    val prints = cases.getJSONArray("print")
    for (i in 0 until prints.length()) {
        val c = prints.getJSONObject(i)
        val got = runCatching { Syntax.print(cat, draft(JSONObject(c.getJSONObject("draft").toString()))) }.getOrElse { "threw $it" }
        check("print ${c.getString("name")}", got == c.getString("text")) { "got  $got\n     want ${c.getString("text")}" }
    }
    val parses = cases.getJSONArray("parse")
    for (i in 0 until parses.length()) {
        val c = parses.getJSONObject(i)
        val text = c.getString("text")
        val r = runCatching { Syntax.parse(cat, text) }
        if (c.has("error")) {
            val msg = r.exceptionOrNull()?.message
            check("error for $text", msg == c.getString("error")) { "got  ${r.exceptionOrNull() ?: "no error"}\n     want ${c.getString("error")}" }
            continue
        }
        val d = r.getOrNull()
        check("read $text", d != null && same(json(d), c.getJSONObject("draft"))) { "got  ${d?.let(::json) ?: r.exceptionOrNull()}\n     want ${c.getJSONObject("draft")}" }
        val again = d?.let { Syntax.print(cat, it) }
        check("read back $text", again == c.getString("again")) { "got  $again\n     want ${c.getString("again")}" }
    }
    val tags = mapOf(Syntax.Part.VERB to "<v>", Syntax.Part.OWN to "<o>", Syntax.Part.FLOW to "<f>", Syntax.Part.NAME to "<n>", Syntax.Part.REF to "<r>",
        Syntax.Part.LABEL to "<l>", Syntax.Part.STR to "<s>", Syntax.Part.LIT to "<#>", Syntax.Part.PUNCT to "<p>")
    val lights = cases.getJSONArray("highlight")
    for (i in 0 until lights.length()) {
        val c = lights.getJSONObject(i)
        val got = Syntax.highlight(c.getString("line"), { tags[it]!! }, "</>")
        check("colour ${c.getString("line")}", got == c.getString("want")) { "got  $got\n     want ${c.getString("want")}" }
    }
    // Laid out on lines for the screen, every line reads back the same.
    val texts = (0 until prints.length()).map { prints.getJSONObject(it).getString("text") } +
        (0 until parses.length()).map { parses.getJSONObject(it) }.filter { !it.has("error") }.map { it.getString("text") }
    for (t in texts) {
        val want = Syntax.print(cat, Syntax.parse(cat, t))
        val laid = Syntax.lines(want)
        val got = runCatching { Syntax.print(cat, Syntax.parse(cat, laid)) }.getOrElse { "threw $it" }
        check("lines $t", got == want) { "laid out\n$laid\n     got  $got\n     want $want" }
    }
    println(Syntax.lines(Syntax.print(cat, Syntax.parse(cat, texts.first { it.startsWith("title \"Restart") }))))
    println("$good ok, $bad failed")
    if (bad > 0) System.exit(1)
}
