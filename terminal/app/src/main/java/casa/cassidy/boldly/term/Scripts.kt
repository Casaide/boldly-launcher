package casa.cassidy.boldly.term

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Plugins as scripts, on Subroutine's contract as it is: `<script> manifest`
 * prints a CUE manifest (JSON is CUE); otherwise one job {"verb", "params"}
 * comes in as JSON on stdin and one JSON answer goes out. Exit 75 is away.
 * Android won't run files from an app's data, so the phone's own shell reads
 * each script.
 */
object Scripts {
    val dir get() = File(Sessions.home, "boldly/plugins").apply { mkdirs() }
    private val plain = Regex("^[a-z][a-z0-9-]{0,31}$")

    class Ran(val code: Int, val out: String, val err: String)
    class Away(msg: String) : Exception(msg)

    fun file(name: String) = File(dir, name).takeIf { plain.matches(name) }

    fun names() = dir.listFiles().orEmpty().filter { it.isFile && plain.matches(it.name) }.map { it.name }.sorted()

    /** Changes when the script changes, so Boldly turns a changed one off until it's looked at again. */
    fun hash(name: String) = file(name)?.readBytes()?.let { b -> MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }.take(16) } ?: ""

    fun run(name: String, args: List<String>, stdin: String, seconds: Long): Ran {
        val f = file(name) ?: return Ran(2, "", "no plugin called $name")
        val pb = ProcessBuilder(listOf("/system/bin/sh", f.path) + args).directory(Sessions.home)
        pb.environment().clear()
        Sessions.env().forEach { pb.environment()[it.substringBefore('=')] = it.substringAfter('=') }
        val p = pb.start()
        val err = StringBuilder()
        val errT = Thread { err.append(p.errorStream.bufferedReader().readText().take(4000)) }.apply { start() }
        p.outputStream.use { it.write(stdin.toByteArray()) }
        val out = StringBuilder()
        val outT = Thread {
            val buf = CharArray(8192); val r = p.inputStream.bufferedReader()
            while (true) { val n = r.read(buf); if (n < 0) break; if (out.length < 1 shl 20) out.append(buf, 0, n) }
        }.apply { start() }
        if (!p.waitFor(seconds, TimeUnit.SECONDS)) { p.destroyForcibly(); return Ran(124, "", "took longer than $seconds seconds") }
        outT.join(1000); errT.join(1000)
        return Ran(p.exitValue(), out.toString(), err.toString().trim())
    }

    fun manifest(name: String) = run(name, listOf("manifest"), "", 10)

    /** A light check that the manifest names this script and has verbs; Boldly's catalog checks the rest. */
    fun check(name: String): String? {
        val r = manifest(name)
        if (r.code != 0) return "manifest exited ${r.code}${if (r.err.isNotEmpty()) ": " + r.err else ""}"
        if (!Regex("""(^|[\s,{])"?name"?\s*:\s*"${Regex.escape(name)}"""").containsMatchIn(r.out)) return "its manifest should say name: \"$name\" (the file's name)"
        if (!Regex("""(^|[\s,{])"?verbs"?\s*:""").containsMatchIn(r.out)) return "its manifest has no verbs"
        return null
    }

    /** One job. Throws Away on exit 75; the answer must be JSON. */
    fun call(name: String, verb: String, params: JSONObject): String {
        val r = run(name, emptyList(), JSONObject().put("verb", verb).put("params", params).toString(), 30)
        if (r.code == 75) throw Away(r.err.ifEmpty { "$name is away" })
        if (r.code != 0) error(r.err.ifEmpty { "$name exited ${r.code}" })
        val t = r.out.trim()
        runCatching { if (t.startsWith("[")) JSONArray(t) else JSONObject(t) }.getOrElse { error("$name answered something that isn't JSON") }
        return t
    }

    /** What Boldly reads: each script's manifest as it printed it, and its hash. Scripts that don't pass the check are left out, with why. */
    fun listing(): JSONObject {
        val list = JSONArray(); val problems = JSONArray()
        names().forEach { n ->
            val why = check(n)
            if (why == null) list.put(JSONObject().put("boldly", 1).put("name", n).put("manifest", manifest(n).out).put("hash", hash(n)))
            else problems.put(JSONObject().put("name", n).put("problem", why))
        }
        return JSONObject().put("plugins", list).put("problems", problems)
    }

    fun create(name: String): String? {
        val f = file(name) ?: return "a plugin name is lowercase letters, digits and -, starting with a letter"
        if (f.exists()) return null
        f.writeText(example(name))
        return null
    }

    private fun example(name: String) = """
        |#!/system/bin/sh
        |# $name: a Boldly plugin. Asked for its manifest it says what it offers;
        |# otherwise one call comes in as JSON on stdin and one JSON answer goes out.
        |# Exit 75 means "away, try later". Change it, then: boldly plugin check $name
        |if [ "${'$'}1" = manifest ]; then
        |  cat <<'CUE'
        |name: "$name", version: "0.1.0"
        |summary: "How long this phone has been on"
        |verbs: {
        |	"phone.uptime": {title: "How long it's been on", tier: "read", params: {}}
        |}
        |CUE
        |  exit 0
        |fi
        |
        |call=${'$'}(cat)
        |up=${'$'}(cut -d. -f1 /proc/uptime)
        |echo "{\"hours\": ${'$'}((up / 3600)), \"minutes\": ${'$'}((up / 60 % 60))}"
        |""".trimMargin()
}
