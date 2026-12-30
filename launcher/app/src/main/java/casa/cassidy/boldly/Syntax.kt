package casa.cassidy.boldly

import org.json.JSONArray
import org.json.JSONObject

// Subroutine's one text form, ported from its syntax package (parse.go,
// print.go, highlight.go, and compose's Say, Quote and Pipes): what the code
// view shows, what you type and share, and what agents write. Files keep
// the stored form (CUE); this is the same steps written for people, one to
// one. Checked against cases Subroutine itself makes: boldly/test/syntax.
//
//   title "Torch when dark" › b = battery.get › flow.if $b.level < 20 { torch.on }
object Syntax {
    class Param(val name: String, val optional: Boolean, val type: String)
    class Verb(val tier: String, val items: String = "", val value: Boolean = false, val params: List<Param> = emptyList())

    // What the syntax needs to know of a verb: its params in order, whether
    // it reads, the field holding its list.
    fun interface Catalog { fun verb(name: String): Verb? }

    class Draft(
        var title: String = "", var every: String = "", var on: String = "", var item: String = "",
        val params: MutableList<String> = ArrayList(), val steps: JSONArray = JSONArray(),
        // start: when: the event it runs on each time, and what its reading is called ("" is "event").
        var `when`: String = "", var whenAs: String = "",
        // start: at a time of day ("7:30"), on days ("weekdays", "sat,sun"; "" every day).
        var at: String = "", var days: String = "",
    ) {
        // A routine file's fields, as Boldly and Subroutine keep them.
        fun routine(name: String): JSONObject = JSONObject().put("name", name).put("title", title.ifEmpty { "Draft" }).apply {
            if (every.isNotEmpty()) put("start", JSONObject().put("every", every))
            if (at.isNotEmpty()) put("start", JSONObject().put("at", at).apply { if (days.isNotEmpty()) put("days", days) })
            if (`when`.isNotEmpty()) put("start", JSONObject().put("when", JSONObject().put("event", `when`).apply { if (whenAs.isNotEmpty() && whenAs != "event") put("as", whenAs) }))
            if (on.isNotEmpty()) { put("on", on); put("item", item.ifEmpty { "item" }) }
            put("params", JSONObject().also { p -> params.forEach { p.put(it, JSONObject()) } })
            put("steps", steps)
        }

        companion object {
            fun of(r: JSONObject) = Draft(
                r.optString("title"), r.optJSONObject("start")?.optString("every").orEmpty(),
                r.optString("on"), r.optString("item"),
                r.optJSONObject("params")?.keys()?.asSequence()?.toMutableList() ?: ArrayList(),
                r.optJSONArray("steps") ?: JSONArray(),
                r.optJSONObject("start")?.optJSONObject("when")?.optString("event").orEmpty(),
                r.optJSONObject("start")?.optJSONObject("when")?.optString("as").orEmpty(),
                r.optJSONObject("start")?.optString("at").orEmpty(),
                r.optJSONObject("start")?.optString("days").orEmpty(),
            )
        }
    }

    // A line that doesn't read: what's wrong, and where (character offsets).
    class Bad(message: String, val start: Int, val end: Int) : Exception(message)

    // ---- Reading ---------------------------------------------------------

    private class Tok(val kind: String, val s: String, val start: Int, val end: Int)

    // A time of day as time.at takes it, and the days it may follow with.
    val AT = Regex("^([01]?[0-9]|2[0-3]):[0-5][0-9]$")
    val DAYS = Regex("^(weekdays|weekends|(mon|tue|wed|thu|fri|sat|sun)(,(mon|tue|wed|thu|fri|sat|sun))*)$")
    private val DAY = Regex("^(weekdays|weekends|mon|tue|wed|thu|fri|sat|sun)$")
    private val NAMED = Regex("^([a-zA-Z_][a-zA-Z0-9_]*)=([^=]|$)")
    private const val STOPS = " \t\r\n;[]{},\""

    private fun lex(text: String): List<Tok> {
        val out = ArrayList<Tok>()
        var i = 0
        while (i < text.length) {
            val r = text[i]
            when {
                r == ' ' || r == '\t' || r == '\r' -> i++
                r == '\n' || r == ';' || r == '›' -> { out += Tok("sep", r.toString(), i, i + 1); i++ }
                r in "[]{}," -> { out += Tok(r.toString(), r.toString(), i, i + 1); i++ }
                r == '"' -> {
                    var j = i + 1
                    while (j < text.length && text[j] != '"') { if (text[j] == '\\') j++; j++ }
                    j = minOf(j + 1, text.length)
                    out += Tok("str", unquote(text.substring(i, j)) ?: text.substring(i, j).trim('"'), i, j)
                    i = j
                }
                else -> {
                    var j = i
                    while (j < text.length) {
                        val c = text[j]
                        if (c == '$' && j + 1 < text.length && text[j + 1] == '{') {
                            val k = text.indexOf('}', j)
                            if (k < 0) { j = text.length; break }
                            j = k + 1; continue
                        }
                        if (c in STOPS || c == '›') break
                        j++
                    }
                    val w = text.substring(i, j)
                    val m = NAMED.find(w)
                    if (m != null) {
                        val k = i + m.groupValues[1].length + 1
                        out += Tok("label", m.groupValues[1], i, k)
                        i = k; continue
                    }
                    out += when {
                        w == "=" -> Tok("=", w, i, j)
                        w.length > 1 && w.endsWith(":") && !w.startsWith("$") -> Tok("label", w.dropLast(1), i, j)
                        else -> Tok("word", w, i, j)
                    }
                    i = j
                }
            }
        }
        return out
    }

    // Go's strconv.Unquote for a double-quoted string; null if it isn't one.
    private fun unquote(q: String): String? {
        if (q.length < 2 || !q.startsWith('"') || !q.endsWith('"')) return null
        val b = StringBuilder()
        var i = 1
        while (i < q.length - 1) {
            val c = q[i]
            if (c == '"' || c == '\n') return null
            if (c != '\\') { b.append(c); i++; continue }
            if (i + 1 >= q.length - 1) return null
            when (val e = q[i + 1]) {
                'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b')
                'f' -> b.append('\u000c'); 'a' -> b.append('\u0007'); 'v' -> b.append('\u000b')
                '\\' -> b.append('\\'); '"' -> b.append('"'); '\'' -> return null
                'u', 'U', 'x' -> {
                    val n = when (e) { 'u' -> 4; 'U' -> 8; else -> 2 }
                    val hex = q.substring(i + 2, minOf(i + 2 + n, q.length - 1))
                    val cp = if (hex.length == n) hex.toIntOrNull(16) else null
                    cp ?: return null
                    b.appendCodePoint(cp); i += n
                }
                else -> return null
            }
            i += 2
        }
        return b.toString()
    }

    private val FOR_TIME = Regex("^[1-9][0-9]*[smh]$")
    private val OPS = mapOf("==" to "==", "=" to "==", "!=" to "!=", ">" to ">", ">=" to ">=", "<" to "<", "<=" to "<=", "empty" to "empty", "notEmpty" to "notEmpty")
    private val JSON_NUMBER = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")

    private fun number(w: String): Number? {
        if (!JSON_NUMBER.matches(w)) return null
        if (!w.contains('.') && !w.contains('e') && !w.contains('E')) w.toIntOrNull()?.let { return it }
        return w.toDouble().let { d -> if (d == Math.floor(d) && !d.isInfinite() && Math.abs(d) < 1e15) d.toLong().let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it } else d }
    }

    // Reads Subroutine text into a draft. Steps go in as presses would: a
    // list a step takes, left out, is fed from the step before.
    fun parse(cat: Catalog, text: String): Draft = Parser(cat, lex(text)).run()

    private class Parser(val cat: Catalog, val toks: List<Tok>) {
        var i = 0
        val d = Draft()

        fun run(): Draft {
            stmts(d.steps, true)
            peek()?.let { fail(it, "`${it.s}` doesn't belong here") }
            return d
        }

        fun peek() = toks.getOrNull(i)
        fun next() = toks.getOrNull(i)?.also { i++ }
        fun fail(t: Tok, what: String): Nothing = throw Bad(what, t.start, maxOf(t.end, t.start + 1))
        fun sep(t: Tok) = t.kind == "sep" || t.kind == "word" && (t.s == ">" || t.s == "|")

        fun stmts(list: JSONArray, top: Boolean) {
            while (true) {
                while (peek()?.let(::sep) == true) i++
                val t = peek() ?: return
                if (t.kind == "}") return
                if (top && header(t)) continue
                stmt(list)
                val n = peek()
                if (n != null && !sep(n) && n.kind != "}") fail(n, "`${n.s}` doesn't belong here: steps are joined by ›")
            }
        }

        fun header(t: Tok): Boolean {
            if (d.steps.length() > 0) return false
            when (t.s) {
                "title" -> {
                    if (t.kind != "word") return false
                    i++
                    val v = next()
                    if (v == null || v.kind != "str" && v.kind != "word") fail(t, "title takes text, in quotes")
                    d.title = v.s
                }
                "time.every", "every" -> {
                    i++
                    val v = next()
                    if (v == null || v.kind != "word") fail(t, "time.every takes how often, e.g. 15m")
                    d.every = v.s
                }
                "time.at" -> {
                    i++
                    val v = next()
                    if (v == null || v.kind != "word" || !AT.matches(v.s)) fail(t, "time.at takes a time of day, e.g. 7:30")
                    d.at = v.s
                    // the days follow as words: weekdays, weekends, or day names (time.at 9:00 sat sun)
                    val days = ArrayList<String>()
                    while (true) {
                        val n = peek()
                        if (n == null || n.kind != "word" || !DAY.matches(n.s)) break
                        i++; days += n.s
                    }
                    d.days = days.joinToString(",")
                    if (d.days.isNotEmpty() && !DAYS.matches(d.days)) fail(t, "time.at takes weekdays, weekends, or day names: time.at 9:00 sat sun")
                }
                "when" -> {
                    i++
                    val ev = next()
                    if (ev == null || ev.kind != "word") fail(t, "when takes the event it runs on: when sensors.light as reading")
                    d.`when` = ev.s; d.whenAs = ""
                    peek()?.takeIf { it.s == "as" }?.let { a ->
                        i++
                        val n = next()
                        if (n == null || n.kind != "word") fail(a, "as takes what the event's reading is called: when sensors.light as reading")
                        d.whenAs = n.s
                    }
                }
                "takes" -> {
                    i++
                    while (true) {
                        val n = peek()
                        if (n == null || n.kind != "word") break
                        i++; d.params += n.s
                        if (peek()?.kind == ",") i++
                    }
                }
                "on" -> {
                    i++
                    val ent = next(); val a = next(); val item = next()
                    if (ent == null || a == null || item == null || a.s != "as") fail(t, "on takes what it is pressed on and its name: on media as film")
                    d.on = ent.s; d.item = item.s
                }
                else -> return false
            }
            return true
        }

        fun stmt(list: JSONArray) {
            val t = next()!!
            when (t.s) {
                "flow.stop", "stop" -> { list.put(JSONObject().put("stop", true)); return }
                "flow.give", "give" -> {
                    val v = value() ?: fail(t, "flow.give takes the value it gives")
                    list.put(JSONObject().put("give", v.it)); return
                }
                "var.set", "set" -> {
                    val name = next(); val eq = next()
                    if (name == null || eq == null || name.kind != "word" || eq.kind != "=") fail(t, "var.set takes a name and a value: var.set count = 0")
                    val v = value() ?: fail(eq, "var.set needs a value after =")
                    list.put(JSONObject().put("set", name.s).put("to", v.it)); return
                }
                "flow.if", "if" -> {
                    val nt = peek()
                    val c = if (nt != null && (nt.s == "notEmpty" || nt.s == "empty")) {
                        i++
                        val v = fedList(list) ?: fail(t, "flow.if ${nt.s} tests the list the step before gives, and there is none")
                        JSONObject().put("value", v).put("op", nt.s)
                    } else cond(t)
                    val s = JSONObject().put("if", c).put("then", JSONArray())
                    peek()?.takeIf { it.s == "for" }?.let { f ->
                        i++
                        val w = peek()
                        if (w != null && w.kind == "word" && FOR_TIME.matches(w.s)) { i++; s.put("for", w.s) }
                        else {
                            val v = value()?.it
                            if (v !is Number || v.toDouble() != Math.floor(v.toDouble())) fail(f, "for takes how many runs in a row or how long: for 2, for 2s")
                            s.put("for", v)
                        }
                    }
                    peek()?.takeIf { it.s == "once" }?.let { o ->
                        i++
                        val n = peek()
                        // once for this if; after empty/notEmpty, once for the list it tests
                        if (n != null && (n.kind == "{" || n.s == "for")) s.put("once", if (c.optString("op") in setOf("empty", "notEmpty")) c.opt("value") else true)
                        else s.put("once", (value() ?: fail(o, "once takes what it is once for: once \$car.items")).it ?: JSONObject.NULL)
                    }
                    list.put(s)
                    block(s.getJSONArray("then"), t)
                    if (peek()?.s == "else") { val e = next()!!; s.put("else", JSONArray()); block(s.getJSONArray("else"), e) }
                    return
                }
                "flow.each", "each" -> {
                    val v: Any? = if (peek()?.s == "as") fedList(list) else value()?.it
                    val a = next(); val name = next()
                    if (v == null || a == null || name == null || a.s != "as") fail(t, "flow.each takes a list and a name for each item: flow.each \$around.devices as device { … }")
                    val s = JSONObject().put("each", v).put("as", name.s).put("do", JSONArray())
                    peek()?.takeIf { it.s == "max" }?.let { m -> i++; s.put("max", (value() ?: fail(m, "max takes a number")).it) }
                    list.put(s)
                    block(s.getJSONArray("do"), t)
                    return
                }
                "flow.repeat", "repeat" -> {
                    val s = JSONObject().put("repeat", JSONArray())
                    list.put(s)
                    block(s.getJSONArray("repeat"), t)
                    val u = next()
                    if (u == null || u.s != "until") fail(t, "flow.repeat { … } needs until and a condition after it")
                    s.put("until", cond(u))
                    return
                }
                "flow.try", "try" -> {
                    val s = JSONObject().put("try", JSONArray())
                    list.put(s)
                    block(s.getJSONArray("try"), t)
                    val c = next()
                    if (c == null || c.s != "catch") fail(t, "flow.try { … } needs catch { … } after it")
                    s.put("catch", JSONArray())
                    block(s.getJSONArray("catch"), c)
                    return
                }
            }
            // [name =] verb args
            var v = t
            var name = ""
            val nt = peek()
            if (nt != null && nt.kind == "=" && t.kind == "word") {
                i++
                name = t.s
                v = next() ?: fail(nt, "a name = needs a verb after it")
            }
            if (v.kind != "word" || !v.s.contains('.')) fail(v, "`${v.s}` isn't a step: a step is a verb like wifi.scan, or a flow like flow.if")
            val s = JSONObject()
            if (v.s.startsWith("my.")) s.put("run", v.s.removePrefix("my.")) else s.put("call", v.s)
            if (name.isNotEmpty()) s.put("as", name)
            val with = JSONObject()
            val positional = ArrayList<Pair<Any?, Tok>>()
            while (true) {
                val a = peek()
                if (a == null || sep(a) || a.kind == "}") break
                if (a.kind == "label") {
                    i++
                    with.put(a.s, (value() ?: fail(a, "${a.s}: needs a value after it")).it ?: JSONObject.NULL)
                    continue
                }
                val at = a
                val x = value() ?: fail(a, "`${a.s}` isn't a value")
                positional += x.it to Tok("", "", at.start, toks[i - 1].end)
            }
            val verb = s.optString("call")
            if (positional.isEmpty() || !listy(positional[0].first)) feed(list, verb, with)
            if (positional.isNotEmpty()) {
                var k = 0
                for (p in cat.verb(verb)?.params.orEmpty()) {
                    if (with.has(p.name) || k >= positional.size) continue
                    with.put(p.name, positional[k].first ?: JSONObject.NULL); k++
                }
                if (k < positional.size) fail(positional[k].second, "$verb takes no more values: write them as label: value")
            }
            if (with.length() > 0) s.put("with", with)
            list.put(s)
        }

        // A list param left out is fed from the step before, as a press
        // would, naming that step if it has no name yet.
        fun feed(list: JSONArray, verb: String, with: JSONObject) {
            val params = cat.verb(verb)?.params.orEmpty()
            var missing = false
            var wantsMap = ""
            for (p in params) if (!with.has(p.name) && !p.optional) when (p.type) {
                "a list" -> missing = true
                "a map" -> if (wantsMap.isEmpty()) wantsMap = p.name
            }
            if (!missing && wantsMap.isEmpty()) return
            val n = list.length()
            if (n == 0) return
            val prev = list.optJSONObject(n - 1) ?: return
            if (!prev.has("call") && !prev.has("run")) return
            if (!prev.has("as")) {
                val fn = prev.optString("call").substringAfter('.', "").ifEmpty { prev.optString("run") }
                prev.put("as", fn.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } + n)
            }
            val as_ = prev.getString("as")
            val pv = cat.verb(prev.optString("call"))
            if (!missing) {
                with.put(wantsMap, "\$" + as_ + if (pv != null && pv.items.isEmpty() && pv.value) ".value" else "")
                return
            }
            if (pv != null && pv.items.isNotEmpty()) {
                params.firstOrNull { !with.has(it.name) && !it.optional && it.type == "a list" }?.let { with.put(it.name, "\$" + as_ + "." + pv.items) }
            }
        }

        // The list the step before gives, naming that step if it has none.
        fun fedList(list: JSONArray): String? {
            val n = list.length()
            if (n == 0) return null
            val prev = list.optJSONObject(n - 1) ?: return null
            val call = prev.optString("call").ifEmpty { return null }
            if (!prev.has("as")) prev.put("as", call.substringAfter('.', "") + n)
            val items = cat.verb(call)?.items.orEmpty()
            return "\$" + prev.getString("as") + if (items.isNotEmpty()) ".$items" else ""
        }

        fun block(into: JSONArray, owner: Tok) {
            val t = next()
            if (t == null || t.kind != "{") fail(owner, "${owner.s} needs { … } with its steps")
            stmts(into, false)
            val e = next()
            if (e == null || e.kind != "}") fail(owner, "${owner.s}'s { has no }")
        }

        fun cond(owner: Tok): JSONObject {
            val v = value() ?: fail(owner, "${owner.s} needs a condition: \$x.count > 0, or \$x.items notEmpty")
            val o = next()
            val op = o?.let { OPS[it.s] } ?: fail(owner, "${owner.s}'s condition needs one of == != > >= < <= empty notEmpty")
            val c = JSONObject().put("value", v.it ?: JSONObject.NULL).put("op", op)
            if (op != "empty" && op != "notEmpty") c.put("than", (value() ?: fail(o, "${o.s} needs a value after it")).it ?: JSONObject.NULL)
            return c
        }

        // One value, boxed so that "nothing" (null) is still a value.
        class Box(val it: Any?)

        fun value(): Box? {
            val t = next() ?: return null
            when (t.kind) {
                "str" -> return Box(t.s)
                "[" -> {
                    val out = JSONArray()
                    while (true) {
                        val n = peek() ?: return null
                        if (n.kind == "]") { i++; return Box(out) }
                        if (n.kind == ",") { i++; continue }
                        out.put((value() ?: return null).it ?: JSONObject.NULL)
                    }
                }
                "{" -> {
                    val out = JSONObject()
                    while (true) {
                        val n = next() ?: return null
                        if (n.kind == "}") return Box(out)
                        if (n.kind == ",") continue
                        if (n.kind != "label") return null
                        out.put(n.s, (value() ?: return null).it ?: JSONObject.NULL)
                    }
                }
                "word" -> return Box(when (t.s) {
                    "true" -> true
                    "false" -> false
                    "nothing" -> null
                    else -> (if (!t.s.startsWith("$")) number(t.s) else null) ?: t.s
                })
            }
            i--
            return null
        }

        fun listy(v: Any?) = v is JSONArray || v is String && v.startsWith("$")
    }

    // ---- Writing ---------------------------------------------------------

    // The draft in Subroutine's text form, on one line.
    fun print(cat: Catalog, d: Draft): String {
        val b = StringBuilder()
        val head = ArrayList<String>()
        if (d.title.isNotEmpty()) head += "title " + quote(d.title)
        if (d.every.isNotEmpty()) head += "time.every " + d.every
        if (d.at.isNotEmpty()) head += ("time.at " + d.at + " " + d.days.replace(",", " ")).trim()
        if (d.on.isNotEmpty()) head += "on " + d.on + " as " + d.item.ifEmpty { "item" }
        if (d.params.isNotEmpty()) head += "takes " + d.params.joinToString(", ")
        if (d.`when`.isNotEmpty()) head += "when " + d.`when` + if (d.whenAs.isNotEmpty() && d.whenAs != "event") " as " + d.whenAs else ""
        head.forEach { b.append(it).append(" › ") }
        Printer(cat, pipes(cat, d.steps), b).steps(d.steps, "")
        return b.toString()
    }

    private class Printer(val cat: Catalog, val pipes: Map<String, String>, val b: StringBuilder) {
        fun steps(list: JSONArray, base: String) {
            for (i in 0 until list.length()) {
                if (i > 0) b.append(" › ")
                step(list.optJSONObject(i) ?: JSONObject(), join(base, "$i"))
            }
        }

        fun block(list: JSONArray?, path: String) {
            b.append("{ ")
            val l = list ?: JSONArray()
            steps(l, path)
            if (l.length() > 0) b.append(" ")
            b.append("}")
        }

        fun step(s: JSONObject, path: String) {
            val as_ = s.optString("as")
            when {
                s.has("call") || s.has("run") -> {
                    if (as_.isNotEmpty() && pipes[next(path)].isNullOrEmpty()) b.append("$as_ = ")
                    val verb = s.optString("call")
                    if (s.has("run")) b.append("my." + s.getString("run")) else b.append(verb)
                    val with = s.optJSONObject("with") ?: JSONObject()
                    for (k in order(verb, with)) {
                        if (pipes[path] == "with.$k") continue
                        b.append(" ").append(k).append(": ").append(say(with.opt(k)))
                    }
                }
                s.has("set") -> b.append("var.set ").append(s.getString("set")).append(" = ").append(say(s.opt("to")))
                s.has("stop") && !s.isNull("stop") -> b.append("flow.stop")
                s.has("give") -> b.append("flow.give ").append(say(s.opt("give")))
                s.has("if") && !s.isNull("if") -> {
                    b.append("flow.if ")
                    val fed = pipes[path] == "if"
                    val c = s.optJSONObject("if") ?: JSONObject()
                    if (fed) b.append(c.opt("op")?.toString() ?: "") else cond(c)
                    (s.opt("for") as? String)?.let { b.append(" for ").append(it) } ?: run { if (s.has("for")) b.append(" for ").append(say(s.opt("for"))) }
                    if (s.opt("once") == true) b.append(" once")
                    else (s.opt("once") as? String)?.let { o -> b.append(if (fed) " once" else " once $o") }
                    b.append(" ")
                    block(s.optJSONArray("then"), "$path.then")
                    val e = s.optJSONArray("else")
                    if (e != null && e.length() > 0) { b.append(" else "); block(e, "$path.else") }
                }
                s.has("each") && !s.isNull("each") -> {
                    b.append("flow.each")
                    if (pipes[path] != "each") b.append(" ").append(say(s.opt("each")))
                    b.append(" as ").append(as_.ifEmpty { "item" })
                    if (s.has("max")) b.append(" max ").append(say(s.opt("max")))
                    b.append(" ")
                    block(s.optJSONArray("do"), "$path.do")
                }
                s.has("repeat") && !s.isNull("repeat") -> {
                    b.append("flow.repeat "); block(s.optJSONArray("repeat"), "$path.repeat")
                    b.append(" until "); cond(s.optJSONObject("until") ?: JSONObject())
                }
                s.has("try") && !s.isNull("try") -> {
                    b.append("flow.try "); block(s.optJSONArray("try"), "$path.try")
                    b.append(" catch "); block(s.optJSONArray("catch"), "$path.catch")
                }
                else -> b.append(s.toString())
            }
        }

        fun cond(c: JSONObject) {
            val op = c.optString("op")
            b.append(say(c.opt("value"))).append(" ").append(op)
            if (op != "empty" && op != "notEmpty") b.append(" ").append(say(c.opt("than")))
        }

        // Params its verb declares, in that order, then any other by name.
        fun order(verb: String, with: JSONObject): List<String> {
            val names = cat.verb(verb)?.params.orEmpty().map { it.name }.filter { with.has(it) }
            return names + with.keys().asSequence().filter { it !in names }.sorted()
        }
    }

    // Steps fed by the one before, as a pipe: their path and what of them is
    // fed ("with.in", "each", "if"), or "-" after a read nothing reads.
    private val BLOCKS = listOf("then", "else", "do", "repeat", "try", "catch")

    private fun pipes(cat: Catalog, steps: JSONArray): Map<String, String> {
        val refs = HashMap<String, Int>()
        countRefs(steps, refs)
        val out = HashMap<String, String>()
        fun walk(list: JSONArray, base: String) {
            for (i in 0 until list.length()) {
                val s = list.opt(i) as? JSONObject
                val path = join(base, "$i")
                if (s != null) for (k in BLOCKS) (s.opt(k) as? JSONArray)?.let { walk(it, "$path.$k") }
                if (s == null) continue
                val as_ = s.optString("as")
                if (as_.isNotEmpty() && (refs[as_] ?: 0) == 0 && cat.verb(s.opt("call")?.toString() ?: "")?.tier == "read") out[next(path)] = "-"
                if (i == 0) continue
                val prev = list.opt(i - 1) as? JSONObject ?: JSONObject()
                val f = fed(cat, prev, s, refs)
                if (f.isNotEmpty()) out[path] = "with.$f" else fedFlow(cat, prev, s, refs).takeIf { it.isNotEmpty() }?.let { out[path] = it }
            }
        }
        walk(steps, "")
        return out
    }

    private fun fed(cat: Catalog, prev: JSONObject, s: JSONObject, refs: Map<String, Int>): String {
        val as_ = prev.optString("as")
        val from = prev.optString("call")
        val verb = s.optString("call")
        val with = s.optJSONObject("with") ?: JSONObject()
        if (as_.isEmpty() || from.isEmpty() || verb.isEmpty() || refs[as_] != 1) return ""
        val items = cat.verb(from)?.items.orEmpty()
        var mapDone = false
        for (p in cat.verb(verb)?.params.orEmpty()) {
            if (p.optional) continue
            val v = with.opt(p.name) as? String ?: ""
            when (p.type) {
                "a list" -> if (items.isNotEmpty() && v == "\$$as_.$items") return p.name
                "a map" -> {
                    if (!mapDone && (v == "\$$as_" || items.isEmpty() && v == "\$$as_.value")) return p.name
                    mapDone = true
                }
            }
        }
        return ""
    }

    private fun fedFlow(cat: Catalog, prev: JSONObject, s: JSONObject, refs: Map<String, Int>): String {
        val as_ = prev.optString("as")
        val from = prev.optString("call")
        if (as_.isEmpty() || from.isEmpty()) return ""
        val items = "\$" + as_ + (cat.verb(from)?.items?.takeIf { it.isNotEmpty() }?.let { ".$it" } ?: "")
        val each = s.opt("each") as? String ?: ""
        if (each.isNotEmpty()) return if (each == items && refs[as_] == 1) "each" else ""
        val c = s.opt("if") as? JSONObject ?: return ""
        if (c.opt("value") != items || c.opt("op") != "empty" && c.opt("op") != "notEmpty") return ""
        val n = refs[as_] ?: 0
        return if (n == 1 && !s.has("once") || n == 2 && s.opt("once") == items) "if" else ""
    }

    // How often each name is read: $name, $name.field, ${name…}.
    private fun countRefs(v: Any?, refs: MutableMap<String, Int>) {
        when (v) {
            is JSONArray -> for (i in 0 until v.length()) countRefs(v.opt(i), refs)
            is JSONObject -> v.keys().forEach { k -> if (k != "as") countRefs(v.opt(k), refs) }
            is String -> {
                var i = 0
                while (i < v.length) {
                    if (v[i] != '$') { i++; continue }
                    var j = i + 1
                    if (j < v.length && v[j] == '{') j++
                    var k = j
                    while (k < v.length && (v[k] == '_' || v[k] == '-' || v[k] in 'a'..'z' || v[k] in 'A'..'Z' || v[k] in '0'..'9')) k++
                    if (k > j) v.substring(j, k).trimEnd('-').let { refs[it] = (refs[it] ?: 0) + 1 }
                    i = maxOf(k, i + 1)
                }
            }
        }
    }

    private fun join(base: String, last: String) = if (base.isEmpty()) last else "$base.$last"
    private fun next(path: String): String {
        val i = path.lastIndexOf('.')
        return path.substring(0, i + 1) + (path.substring(i + 1).toInt() + 1)
    }

    // One value as written.
    fun say(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "nothing"
        is String -> if (plain(v)) v else quote(v)
        is JSONArray -> (0 until v.length()).joinToString(", ", "[", "]") { say(v.opt(it)) }
        is JSONObject -> v.keys().asSequence().sorted().joinToString(", ", "{", "}") { "$it: " + say(v.opt(it)) }
        is Double, is Float -> v.toDouble().let { d -> if (d.isNaN() || d.isInfinite()) d.toString() else java.math.BigDecimal(d.toString()).stripTrailingZeros().toPlainString() }
        is java.math.BigDecimal -> v.stripTrailingZeros().toPlainString()
        else -> v.toString()
    }

    // Text in double quotes, escaped as Go's JSON escapes it (< > & kept).
    fun quote(s: String): String {
        val b = StringBuilder("\"")
        for (c in s) when (c) {
            '"' -> b.append("\\\""); '\\' -> b.append("\\\\")
            '\n' -> b.append("\\n"); '\r' -> b.append("\\r"); '\t' -> b.append("\\t")
            '\b' -> b.append("\\b"); '\u000c' -> b.append("\\f")
            '\u2028', '\u2029' -> b.append(String.format("\\u%04x", c.code))
            else -> if (c < ' ') b.append(String.format("\\u%04x", c.code)) else b.append(c)
        }
        return b.append('"').toString()
    }

    private val KEEP_QUOTED = setOf("true", "false", "nothing", "else", "catch", "until", "once", "for", "as", "max", "takes", ">", "<", ">=", "<=", "==", "!=", "empty", "notEmpty")

    // Text that reads back as itself unquoted.
    private fun plain(s: String): Boolean {
        if (s.isEmpty() || s.any { it in " \t\n\"'[]{},:›;|=" } || s.startsWith("#")) return s.startsWith("\${") && s.none { it in " \t\n\"" }
        if (s.startsWith("$")) return true
        if (isFloat(s)) return false
        return s !in KEEP_QUOTED
    }

    // Go's strconv.ParseFloat accepts it (decimal, hex, inf, nan; _ only
    // with a base prefix).
    private val GO_FLOAT = Regex("[+-]?(([0-9]+(\\.[0-9]*)?|\\.[0-9]+)([eE][+-]?[0-9]+)?|0[xX](_?[0-9a-fA-F])*(\\.([0-9a-fA-F](_?[0-9a-fA-F])*)?)?[pP][+-]?[0-9]+|0[xX]\\.[0-9a-fA-F](_?[0-9a-fA-F])*[pP][+-]?[0-9]+|(?i:inf|infinity|nan))")
    private fun isFloat(s: String) = GO_FLOAT.matches(s)

    // The one-line form laid out for a screen: each step on its own line,
    // the steps inside { } indented. New lines are separators too, so it
    // reads back the same.
    fun lines(text: String): String {
        val toks = lex(text)
        val b = StringBuilder()
        val stack = ArrayList<Boolean>() // true: a block of steps, false: a value's { } or [ ]
        var expect = false
        var skip = false
        var prevEnd = 0
        fun pad() = "  ".repeat(stack.count { it })
        for ((i, t) in toks.withIndex()) {
            val gap = text.substring(prevEnd, t.start)
            prevEnd = t.end
            val inValue = stack.isNotEmpty() && !stack.last()
            when {
                t.kind == "sep" && !inValue -> { b.append("\n"); skip = true; continue }
                t.kind == "{" && expect && !inValue && toks.getOrNull(i + 1)?.kind != "label" -> {
                    expect = false
                    stack += true
                    if (toks.getOrNull(i + 1)?.kind == "}") { b.append(" {"); skip = false; continue }
                    b.append(" {\n").append(pad()); skip = true; continue
                }
                t.kind == "}" && stack.lastOrNull() == true -> {
                    stack.removeAt(stack.size - 1)
                    if (toks.getOrNull(i - 1)?.kind == "{") b.append(" }") else b.append("\n").append(pad()).append("}")
                    skip = false; continue
                }
            }
            if (t.kind == "{" || t.kind == "[") stack += false
            if ((t.kind == "}" || t.kind == "]") && stack.isNotEmpty()) stack.removeAt(stack.size - 1)
            if (t.kind == "word" && t.s in setOf("flow.if", "if", "flow.each", "each", "flow.repeat", "repeat", "flow.try", "try", "else", "catch") && !inValue) expect = true
            if (b.isNotEmpty() && b.last() == '\n') b.append(pad())
            if (!skip) b.append(gap)
            skip = false
            b.append(text, t.start, t.end)
        }
        return b.toString()
    }

    // ---- Colour ----------------------------------------------------------

    enum class Part { VERB, OWN, FLOW, NAME, REF, LABEL, STR, LIT, PUNCT }

    private val WORDS = setOf("title", "takes", "as", "else", "on", "item")

    // Each part of a line and what it is, for colouring; the text itself is
    // left alone. Parts not listed (plain words) take the ink.
    fun parts(line: String): List<Triple<Int, Int, Part>> {
        val toks = lex(line)
        val out = ArrayList<Triple<Int, Int, Part>>()
        for ((i, t) in toks.withIndex()) {
            val part = when (t.kind) {
                "sep", "=", "{", "}", "[", "]", "," -> Part.PUNCT
                "str" -> Part.STR
                "label" -> Part.LABEL
                else -> {
                    val w = t.s
                    val prev = if (i > 0) toks[i - 1].s else ""
                    when {
                        w.startsWith("$") -> Part.REF
                        w in WORDS || w.startsWith("flow.") -> Part.FLOW
                        w.startsWith("my.") -> Part.OWN
                        i + 1 < toks.size && toks[i + 1].kind == "=" || prev == "takes" || prev == "as" -> Part.NAME
                        isFloat(w) || w == "true" || w == "false" -> Part.LIT
                        w.contains('.') -> Part.VERB
                        else -> null
                    }
                }
            } ?: continue
            out += Triple(t.start, t.end, part)
        }
        return out
    }

    // highlight.go's Highlight: each part wrapped in its colour and a reset.
    fun highlight(line: String, colour: (Part) -> String, reset: String): String {
        val b = StringBuilder()
        var at = 0
        for ((s, e, p) in parts(line)) { b.append(line, at, s).append(colour(p)).append(line, s, e).append(reset); at = e }
        return b.append(line.substring(at)).toString()
    }
}
