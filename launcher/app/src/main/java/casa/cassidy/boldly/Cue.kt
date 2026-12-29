package casa.cassidy.boldly

import org.json.JSONArray
import org.json.JSONObject

// Plain-data CUE, which Boldly's files are written in (JSON is CUE too):
// structs with bare or quoted keys and no outer braces, "a: b: c"
// shorthand, lists, strings, numbers, true/false/null, // comments, commas
// or new lines between fields. Anything else (types, constraints,
// references) is an error naming the line. Comments are kept when Boldly
// writes a file back: read them with notes(), give them to write().
object Cue {
    class Bad(message: String) : Exception(message)

    fun parse(text: String): JSONObject = Reader(text).file()

    // A manifest or schema: types and constraints (int & >0, *"x" | "y",
    // [...string]) come back as their text, plain values as values.
    fun loose(text: String): JSONObject = Reader(text, true).file()

    // A type or constraint read loosely (number, int & >0): written back as it was.
    class Raw(val text: String) { override fun toString() = text; override fun equals(other: Any?) = other is Raw && other.text == text; override fun hashCode() = text.hashCode() }

    // The comments in a file, by where they sit: "home.items" for the line
    // above a field, "home.items>" for one after it on its line, "x}" for
    // the end of a struct. List items go by their contents ("items[{...}]")
    // and by place ("items[#2]").
    fun notes(text: String): Map<String, String> = runCatching { Reader(text, true, notes = HashMap()).also { it.file() }.notes!! }.getOrDefault(emptyMap())

    // A file in plain CUE: no outer braces, one field a line, tabs, the
    // comments from notes() where their fields still are.
    fun write(o: JSONObject, notes: Map<String, String> = emptyMap()): String = Writer(notes).file(o)

    private val IDENT = Regex("^[A-Za-z\$][A-Za-z0-9_\$]*$")
    private val WORDS = setOf("package", "import", "for", "in", "if", "let", "true", "false", "null", "div", "mod", "quo", "rem", "_", "len", "close", "and", "or")

    fun key(k: String) = if (IDENT.matches(k) && k !in WORDS) k else Syntax.quote(k)

    private class Writer(val notes: Map<String, String>) {
        val b = StringBuilder()

        fun file(o: JSONObject): String { fields(o, "", ""); return b.toString() }

        fun lead(path: String, indent: String) { notes[path]?.lines()?.forEach { b.append(indent).append(it).append('\n') } }
        fun tail(path: String) { notes["$path>"]?.let { b.append("  ").append(it) } }

        fun fields(o: JSONObject, path: String, indent: String) {
            for (k in o.keys().asSequence().toList()) {
                val p = if (path.isEmpty()) k else "$path.$k"
                lead(p, indent)
                b.append(indent).append(key(k)).append(": ")
                value(o.opt(k), p, indent)
                tail(p)
                b.append('\n')
            }
            lead("$path}", indent)
        }

        fun flat(v: Any?) = v !is JSONObject && v !is JSONArray
        fun short(v: Any?, path: String): Boolean {
            if (notes.keys.any { !it.endsWith("=") && (it.startsWith("$path.") || it.startsWith("$path[")) }) return false
            return when (v) {
                is JSONObject -> v.keys().asSequence().all { k -> v.opt(k).let { flat(it) || it is JSONArray && (0 until it.length()).all { n -> flat(it.opt(n)) } } } && v.toString().length <= 64
                is JSONArray -> (0 until v.length()).all { flat(v.opt(it)) || short(v.opt(it), "$path[#$it]") } && v.toString().length <= 72
                else -> true
            }
        }

        fun inline(v: Any?): String = when (v) {
            is JSONObject -> v.keys().asSequence().joinToString(", ", "{", "}") { key(it) + ": " + inline(v.opt(it)) }
            is JSONArray -> (0 until v.length()).joinToString(", ", "[", "]") { inline(v.opt(it)) }
            is String -> Syntax.quote(v)
            is Raw -> v.text
            null, JSONObject.NULL -> "null"
            is Double -> if (v == Math.floor(v) && !v.isInfinite() && Math.abs(v) < 1e15) v.toLong().toString() else v.toString()
            else -> v.toString()
        }

        fun value(v: Any?, path: String, indent: String) {
            when {
                v is JSONObject && v.length() == 0 -> b.append("{}")
                v is JSONArray && v.length() == 0 -> b.append("[]")
                short(v, path) -> b.append(inline(v))
                v is JSONObject -> { b.append("{\n"); fields(v, path, "$indent\t"); b.append(indent).append("}") }
                v is JSONArray -> {
                    b.append("[\n")
                    for (n in 0 until v.length()) {
                        val e = v.opt(n)
                        val p = "$path[" + inline(e) + "]"
                        // By contents; by place only when what was there has gone.
                        val was = notes["$path[#$n]="]
                        val gone = was != null && (0 until v.length()).none { "$path[" + inline(v.opt(it)) + "]" == was }
                        val at = if (notes.containsKey(p) || notes.containsKey("$p>") || !gone) p else "$path[#$n]"
                        lead(at, "$indent\t")
                        b.append(indent).append('\t')
                        value(e, at, "$indent\t")
                        b.append(',')
                        tail(at)
                        b.append('\n')
                    }
                    b.append(indent).append("]")
                }
                else -> b.append(inline(v))
            }
        }
    }

    private class Reader(val s: String, val loose: Boolean = false, val notes: HashMap<String, String>? = null) {
        var i = 0
        // Comment lines since the last field, waiting for the next one.
        val pending = ArrayList<String>()
        fun take(at: String) { if (notes != null && pending.isNotEmpty()) { notes[at] = (listOfNotNull(notes[at]) + pending).joinToString("\n"); pending.clear() } }
        // A comment after a value on the same line.
        fun after(at: String) {
            if (notes == null) return
            var j = i
            while (j < s.length && (s[j] == ' ' || s[j] == '\t' || s[j] == ',')) j++
            if (s.startsWith("//", j)) { val e = s.indexOf('\n', j).let { if (it < 0) s.length else it }; notes["$at>"] = s.substring(j, e).trimEnd(); i = e }
        }

        fun line() = s.substring(0, minOf(i, s.length)).count { it == '\n' } + 1
        fun fail(what: String): Nothing = throw Bad("line ${line()}: $what")

        fun space() {
            while (i < s.length) {
                val c = s[i]
                if (c == ' ' || c == '\t' || c == '\r' || c == '\n') i++
                else if (s.startsWith("//", i)) { val st = i; while (i < s.length && s[i] != '\n') i++; if (notes != null) pending += s.substring(st, i).trimEnd() }
                else break
            }
        }

        fun file(): JSONObject {
            space()
            if (i < s.length && s.startsWith("package", i)) { while (i < s.length && s[i] != '\n') i++ }
            // A whole file in braces is plain JSON (or CUE written that way).
            val o = if (i < s.length && s[i] == '{') { i++; fields('}', "") } else fields('\u0000', "")
            space()
            if (i < s.length) fail("unexpected '${s[i]}'")
            return o
        }

        // Fields up to `end` (or the end of the text for '\u0000').
        fun fields(end: Char, path: String): JSONObject {
            val o = JSONObject()
            while (true) {
                space()
                if (i >= s.length) { if (end == '\u0000') { take("$path}"); return o }; fail("missing '$end'") }
                if (s[i] == end) { take("$path}"); i++; return o }
                field(o, path)
                if (i < s.length && s[i] == ',') i++
            }
        }

        fun field(into: JSONObject, path: String) {
            val k = key()
            val at = if (path.isEmpty()) k else "$path.$k"
            take(at)
            space()
            if (i >= s.length || s[i] != ':') fail("expected ':' after $k")
            i++
            space()
            // a: b: c is a: {b: c}
            val save = i
            val maybe = runCatching { key() }.getOrNull()
            space()
            if (maybe != null && i < s.length && s[i] == ':' && (i + 1 >= s.length || s[i + 1] != ':')) {
                i = save
                val inner = into.optJSONObject(k) ?: JSONObject()
                field(inner, at)
                into.put(k, inner)
                return
            }
            i = save
            val v = value(at)
            after(at)
            val had = into.opt(k)
            if (had is JSONObject && v is JSONObject) v.keys().forEach { had.put(it, v.get(it)) } else into.put(k, v)
        }

        fun key(): String {
            if (i < s.length && s[i] == '"') return string()
            val start = i
            while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] == '$' || s[i] == '#')) i++
            if (i == start) fail("expected a name")
            val k = s.substring(start, i)
            if (i < s.length && (s[i] == '?' || s[i] == '!')) i++
            return k
        }

        fun value(at: String = ""): Any {
            space()
            if (!loose) return plain(at)
            val start = i
            // A list type ([...string], [_, ...]) is its text.
            if (i < s.length && s[i] == '[') { val r = raw(); if (r.text.contains("...")) return r; i = start }
            val v = runCatching { plain(at) }.getOrNull()
            var j = i
            while (j < s.length && (s[j] == ' ' || s[j] == '\t')) j++
            if (v != null && (j >= s.length || s[j] !in "|&")) return v
            i = start
            return raw()
        }

        // An expression as written, up to the end of its field.
        fun raw(): Raw {
            val start = i
            var depth = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '"') { string(); continue }
                if (s.startsWith("//", i) && depth == 0) break
                if (c in "([{") depth++
                if (c in ")]}") { if (depth == 0) break; depth-- }
                if (depth == 0 && (c == ',' || c == '\n')) break
                i++
            }
            if (i == start) fail("expected a value")
            return Raw(s.substring(start, i).trim())
        }

        fun plain(at: String): Any {
            if (i >= s.length) fail("expected a value")
            return when (val c = s[i]) {
                '{' -> { i++; fields('}', at) }
                '[' -> { i++; list(at) }
                '"' -> string()
                else -> when {
                    c == '-' || c.isDigit() -> number()
                    s.startsWith("true", i) -> { i += 4; true }
                    s.startsWith("false", i) -> { i += 5; false }
                    s.startsWith("null", i) -> { i += 4; JSONObject.NULL }
                    else -> fail("Boldly only reads plain values here, not '${s.substring(i, minOf(s.length, i + 12)).substringBefore('\n')}'")
                }
            }
        }

        fun list(path: String): JSONArray {
            val a = JSONArray()
            while (true) {
                space()
                if (i >= s.length) fail("missing ']'")
                if (s[i] == ']') { take("$path]"); i++; return a }
                val lead = ArrayList(pending); pending.clear()
                val n = a.length()
                val v = value("$path[#$n]")
                a.put(v)
                val key = "$path[" + Writer(emptyMap()).inline(v) + "]"
                if (notes != null) {
                    notes["$path[#$n]="] = key
                    if (lead.isNotEmpty()) { notes["$path[#$n]"] = lead.joinToString("\n"); notes[key] = notes["$path[#$n]"]!! }
                    val st = i
                    after("$path[#$n]")
                    if (i != st) notes[key + ">"] = notes["$path[#$n]>"]!!
                    if (i == st) { space(); if (i < s.length && s[i] == ',') { i++; after("$path[#$n]"); notes["$path[#$n]>"]?.let { notes[key + ">"] = it } } }
                } else { space(); if (i < s.length && s[i] == ',') i++ }
            }
        }

        fun number(): Any {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '_')) i++
            val t = s.substring(start, i).replace("_", "")
            return t.toLongOrNull()?.let { if (it in Int.MIN_VALUE..Int.MAX_VALUE) it.toInt() else it } ?: t.toDoubleOrNull() ?: fail("bad number $t")
        }

        fun string(): String {
            if (s.startsWith("\"\"\"", i)) {
                i += 3
                val end = s.indexOf("\"\"\"", i).takeIf { it >= 0 } ?: fail("missing \"\"\"")
                val body = s.substring(i, end).trimIndent().trim('\n')
                i = end + 3
                return body
            }
            i++
            val b = StringBuilder()
            while (true) {
                if (i >= s.length) fail("missing '\"'")
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> {
                        val e = s[i++]
                        when (e) {
                            'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r')
                            'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> b.append(e)
                        }
                    }
                    else -> b.append(c)
                }
            }
        }
    }
}
