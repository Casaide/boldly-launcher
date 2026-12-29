package casa.cassidy.boldly.kit

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import casa.cassidy.boldly.Problem
import casa.cassidy.boldly.Verb
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// Subroutine's standard parts (casaide/subroutine std: list, num, rand, text,
// map, time), Boldly's notices (casaide/boldly notice) and the net and
// person plugins, with the same names, params and answers, so routines move
// between Boldly's Go engine and this one unchanged.
internal class Blocks(private val context: Context) {

    val verbs: List<Verb> = listOf(
        // ---- list ----
        Verb("list.where", "Where", "read", "list", "Keeps the items whose field matches",
            mapOf("in" to "[...]", "field" to "string", "op" to "\"=\" | \"!=\" | \">\" | \"<\"", "value" to "_")) { p ->
            items(arr(p, "in").filter { holds(field(it, p.optString("field")), p.optString("op"), p.opt("value")) })
        },
        Verb("list.sort", "Sort", "read", "list", "Sorts items by a field", mapOf("in" to "[...]", "field" to "string", "desc?" to "bool | *false")) { p ->
            val f = p.optString("field")
            val sorted = arr(p, "in").sortedWith { a, b -> compare(field(a, f), field(b, f)) }
            items(if (p.optBoolean("desc")) sorted.reversed() else sorted)
        },
        Verb("list.first", "First", "read", "list", "The first n items", mapOf("in" to "[...]", "n?" to "int & >=1 | *1")) { p ->
            items(arr(p, "in").take(maxOf(1, p.optInt("n", 1))))
        },
        Verb("list.get", "Item at", "read", "list", "One item by position; -1 is the last", mapOf("in" to "[...]", "at" to "int")) { p ->
            val a = arr(p, "in"); var at = p.optInt("at"); if (at < 0) at += a.size
            if (at !in a.indices) throw Problem("No item at ${p.optInt("at")} of ${a.size}")
            JSONObject().put("value", a[at])
        },
        Verb("list.count", "Count", "read", "list", "How many items", mapOf("in" to "[...]")) { p -> JSONObject().put("count", arr(p, "in").size) },
        // ---- num ----
        num("num.add", "Add") { a, b -> a + b }, num("num.sub", "Take away") { a, b -> a - b }, num("num.mul", "Times") { a, b -> a * b },
        num("num.div", "Divide") { a, b -> if (b == 0.0) throw Problem("Can't divide by zero") else a / b },
        num("num.mod", "Remainder") { a, b -> if (b == 0.0) throw Problem("Can't divide by zero") else a % b },
        num("num.min", "Smaller") { a, b -> minOf(a, b) }, num("num.max", "Bigger") { a, b -> maxOf(a, b) },
        Verb("num.round", "Round", "read", "number", "Rounds to a whole number", mapOf("a" to "number")) { p -> value(Math.round(p.optDouble("a", 0.0)).toDouble()) },
        // ---- rand ----
        Verb("rand.int", "Number", "read", "chance", "A whole number from..to, by chance", mapOf("from" to "int", "to" to "int")) { p ->
            val from = p.optInt("from"); val to = p.optInt("to")
            if (to < from) throw Problem("To ($to) is below from ($from)")
            value(kotlin.random.Random.nextInt(from, to + 1))
        },
        Verb("rand.pick", "One of", "read", "chance", "One item, by chance", mapOf("in" to "[_, ...]")) { p ->
            val a = arr(p, "in"); if (a.isEmpty()) throw Problem("Nothing to pick from")
            value(a.random())
        },
        // ---- text ----
        Verb("text.join", "Join", "read", "text", "Joins items into one text", mapOf("in" to "[...]", "with?" to "string | *\"\"")) { p ->
            value(arr(p, "in").joinToString(p.optString("with")) { it?.toString() ?: "" })
        },
        Verb("text.split", "Split", "read", "text", "Splits text on a separator", mapOf("a" to "string", "with" to "string")) { p ->
            value(JSONArray(p.optString("a").split(p.optString("with"))))
        },
        Verb("text.has", "Has", "read", "text", "Whether text contains other text", mapOf("a" to "string", "b" to "string")) { p -> value(p.optString("a").contains(p.optString("b"))) },
        Verb("text.length", "Length", "read", "text", "How many letters", mapOf("a" to "string")) { p -> value(p.optString("a").codePointCount(0, p.optString("a").length)) },
        // ---- map ----
        Verb("map.get", "Get", "read", "list", "One field of a record", mapOf("in" to "{...}", "key" to "string")) { p -> value(p.optJSONObject("in")?.opt(p.optString("key"))) },
        Verb("map.set", "Set", "read", "list", "A record with one field changed", mapOf("in" to "{...}", "key" to "string", "to" to "_")) { p ->
            value(JSONObject((p.optJSONObject("in") ?: JSONObject()).toString()).put(p.optString("key"), p.opt("to")))
        },
        Verb("map.keys", "Fields", "read", "list", "A record's field names, sorted", mapOf("in" to "{...}")) { p ->
            value(JSONArray(p.optJSONObject("in")?.keys()?.asSequence()?.sorted()?.toList().orEmpty()))
        },
        // ---- time ----
        Verb("time.now", "Now", "read", "clock", "The time now") {
            val t = java.time.ZonedDateTime.now()
            JSONObject().put("value", System.currentTimeMillis()).put("text", t.format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                .put("hour", t.hour).put("weekday", t.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH))
        },
        Verb("time.wait", "Wait", "read", "clock", "Waits, then goes on: 30s, 5m, 1h", mapOf("for" to "=~\"^[1-9][0-9]*[smh]$\"")) { p ->
            Thread.sleep(duration(p.optString("for"))); JSONObject()
        },
        // ---- notice ----
        Verb("notice.tell", "Tell me", "act", "bell", "A notice on home until it's cleared",
            mapOf("title" to "string & =~\"^.{1,80}$\"", "text?" to "string & =~\"^.{0,400}$\"", "open?" to "string & =~\"^/[^\\\\s]{0,200}$\""),
            would = { "Tell you \"${it.optString("title")}\"" }) { p -> Notices.tell(context, p) },
        Verb("notice.list", "Told", "read", "bell", "The notices your routines told you") { JSONObject().put("notices", Notices.list(context)) },
        Verb("notice.clear", "Clear", "act", "bell", "Clears a notice", mapOf("id" to "string"), would = { "Clear the notice" }) { p -> Notices.clear(context, p.optString("id")) },
        // ---- person (the people plugin; a phone is its owner's alone) ----
        Verb("person.me", "Me", "read", "person", "Who is using this phone") { JSONObject().put("person", JSONObject().put("id", "me").put("name", "Me").put("role", "owner")) },
        // ---- net (netcheck) ----
        Verb("net.ping", "Is it up", "read", "net", "Whether a machine answers on the network",
            mapOf("host" to "string & =~\"^[A-Za-z0-9]([A-Za-z0-9.:-]{0,252})$\"", "port?" to "int & >=1 & <=65535")) { p -> ping(p.optString("host"), p.optInt("port", 0)) },
        Verb("net.scan", "Who is here", "read", "net", "Every machine on this Wi-Fi that answers on a common port") { JSONObject().put("hosts", scan()) },
    )

    // ---- helpers -----------------------------------------------------------------

    private fun num(name: String, title: String, f: (Double, Double) -> Double) =
        Verb(name, title, "read", "number", title, mapOf("a" to "number", "b" to "number")) { p -> value(f(p.optDouble("a", 0.0), p.optDouble("b", 0.0))) }

    private fun value(v: Any?) = JSONObject().put("value", v ?: JSONObject.NULL)
    private fun items(l: List<Any?>) = JSONObject().put("items", JSONArray(l))
    private fun arr(p: JSONObject, k: String): List<Any?> = p.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.opt(it) } } ?: emptyList()
    private fun field(x: Any?, name: String) = (x as? JSONObject)?.opt(name)
    private fun num(x: Any?): Double? = (x as? Number)?.toDouble()

    // Subroutine std's list.where: = and != compare as text; > and < need numbers.
    private fun holds(v: Any?, op: String, want: Any?) = when (op) {
        "=" -> v.toString() == want.toString()
        "!=" -> v.toString() != want.toString()
        ">" -> num(v)?.let { a -> num(want)?.let { a > it } } ?: false
        "<" -> num(v)?.let { a -> num(want)?.let { a < it } } ?: false
        else -> false
    }

    private fun compare(a: Any?, b: Any?): Int {
        val x = num(a); val y = num(b)
        return if (x != null && y != null) x.compareTo(y) else a.toString().compareTo(b.toString())
    }

    private fun ping(host: String, port: Int): JSONObject {
        val addr = runCatching { InetAddress.getByName(host) }.getOrElse { throw Problem("No machine called $host") }
        val ports = if (port > 0) listOf(port) else COMMON
        val start = System.nanoTime()
        val up = ports.any { knock(addr, it, 800) }
        val ms = (System.nanoTime() - start) / 1_000_000
        return JSONObject().put("check", JSONObject().put("id", host).put("name", host).put("status", if (up) "ok" else "down")
            .put("detail", if (up) "answers ($ms ms)" else "no answer"))
    }

    // Any answer, even "nothing listens here", means the machine is up.
    private fun knock(addr: InetAddress, port: Int, ms: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(addr, port), ms) }; true
    } catch (e: java.net.ConnectException) { e.message?.contains("ECONNREFUSED") == true } catch (_: Exception) { false }

    private fun scan(): JSONArray {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val lp: LinkProperties = cm.activeNetwork?.let { cm.getLinkProperties(it) } ?: throw Problem("Not on a network")
        val me = lp.linkAddresses.firstOrNull { it.address is Inet4Address } ?: throw Problem("This network has no IPv4 address to scan")
        val b = me.address.address
        val pool = Executors.newFixedThreadPool(32)
        try {
            val jobs = (1..254).filter { it != (b[3].toInt() and 0xff) }.map { n ->
                pool.submit(Callable {
                    val a = InetAddress.getByAddress(byteArrayOf(b[0], b[1], b[2], n.toByte()))
                    val open = COMMON.filter { p -> runCatching { Socket().use { it.connect(InetSocketAddress(a, p), 300) }; true }.getOrDefault(false) }
                    if (open.isEmpty() && !knock(a, 80, 300)) null
                    else JSONObject().put("id", a.hostAddress).put("address", a.hostAddress).put("name", a.canonicalHostName.takeIf { it != a.hostAddress } ?: "").put("ports", JSONArray(open))
                })
            }
            return JSONArray(jobs.mapNotNull { runCatching { it.get(10, TimeUnit.SECONDS) }.getOrNull() })
        } finally { pool.shutdownNow() }
    }

    companion object {
        val COMMON = listOf(22, 80, 443, 445, 8080, 8096, 19999, 3000, 5000, 62078)
        fun duration(s: String): Long {
            val n = s.dropLast(1).toLongOrNull() ?: throw Problem("How long? Say 30s, 5m or 1h")
            return when (s.last()) { 's' -> n * 1000; 'm' -> n * 60_000; 'h' -> n * 3_600_000; else -> throw Problem("How long? Say 30s, 5m or 1h") }
        }
    }
}

// Boldly's notices: kept in filesDir/notices.json, newest first, 50 at most.
// Each change is broadcast (casa.cassidy.boldly.NOTICE, this app only) so home
// can show it; a verb itself draws nothing.
object Notices {
    const val CHANGED = "casa.cassidy.boldly.NOTICE"
    private fun file(c: Context) = File(c.filesDir, "notices.json")

    @Synchronized fun list(c: Context): JSONArray = runCatching { JSONArray(file(c).readText()) }.getOrDefault(JSONArray())

    @Synchronized fun tell(c: Context, p: JSONObject): JSONObject {
        val n = JSONObject().put("id", java.util.UUID.randomUUID().toString().take(8)).put("title", p.optString("title"))
            .put("text", p.optString("text")).put("open", p.optString("open")).put("at", System.currentTimeMillis())
        val all = JSONArray().put(n)
        val old = list(c)
        for (i in 0 until minOf(old.length(), 49)) all.put(old.get(i))
        save(c, all)
        return JSONObject().put("notice", n)
    }

    @Synchronized fun clear(c: Context, id: String): JSONObject {
        val old = list(c)
        save(c, JSONArray((0 until old.length()).map { old.getJSONObject(it) }.filter { it.optString("id") != id }))
        return JSONObject()
    }

    private fun save(c: Context, a: JSONArray) {
        val tmp = File(c.filesDir, ".notices.tmp"); tmp.writeText(a.toString()); tmp.renameTo(file(c))
        c.sendBroadcast(Intent(CHANGED).setPackage(c.packageName))
    }
}

