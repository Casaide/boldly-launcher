package casa.cassidy.boldly

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL

private var failed = 0
private fun check(what: String, ok: Boolean) { if (ok) println("ok   $what") else { println("FAIL $what"); failed++ } }

// A stand-in Jellyfin that serves one file with ranges, and can be switched off.
private class Server(val body: ByteArray) {
    var up = true
    var asked = 0
    val http: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/v") { x ->
            asked++
            if (!up) { x.sendResponseHeaders(503, -1); x.close(); return@createContext }
            val r = x.requestHeaders.getFirst("Range")?.substringAfter('=')
            val s = r?.substringBefore('-')?.toLongOrNull() ?: 0L
            val e = r?.substringAfter('-', "")?.toLongOrNull()?.coerceAtMost(body.size - 1L) ?: (body.size - 1L)
            x.responseHeaders.add("Content-Type", "video/mp4")
            x.responseHeaders.add("Content-Range", "bytes $s-$e/${body.size}")
            x.sendResponseHeaders(if (r != null) 206 else 200, e - s + 1)
            x.responseBody.use { it.write(body, s.toInt(), (e - s + 1).toInt()) }
        }
        start()
    }
    val url get() = "http://127.0.0.1:${http.address.port}/v/file"
}

private fun get(url: String, range: String? = null): Pair<Int, ByteArray> {
    val c = URL(url).openConnection() as HttpURLConnection
    range?.let { c.setRequestProperty("Range", it) }
    return try { c.responseCode to (runCatching { c.inputStream.use { it.readBytes() } }.getOrDefault(ByteArray(0))) } finally { c.disconnect() }
}

fun main() {
    val body = ByteArray(3 * 1024 * 1024 + 123) { (it * 31 + 7).toByte() }
    val jf = Server(body)
    val dir = kotlin.io.path.createTempDirectory("keep").toFile()
    val keep = Keep.of(android.content.Context(dir))
    keep.space = 100L * 1024 * 1024
    val id = "0123456789abcdef0123456789abcdef"
    val o = JSONObject().put("Id", id).put("Name", "Test")
    val local = keep.url(o, jf.url, mapOf("Authorization" to "x"))

    check("answers on the phone itself", local.startsWith("http://127.0.0.1:"))
    check("a wrong secret gets nothing", get(local.replace(Regex("k=\\w+"), "k=nope")).first == 404)
    val (code, all) = get(local)
    check("whole file, byte for byte", code == 200 && all.contentEquals(body))
    val (c2, part) = get(local, "bytes=1000-1999")
    check("a range, byte for byte", c2 == 206 && part.contentEquals(body.copyOfRange(1000, 2000)))
    val (c3, tail) = get(local, "bytes=3000000-")
    check("an open range to the end", c3 == 206 && tail.contentEquals(body.copyOfRange(3000000, body.size)))

    // Filling finishes on its own (Wi-Fi), then plays with Jellyfin gone.
    var waited = 0
    while (!keep.kept(id) && waited < 100) { Thread.sleep(50); waited++ }
    check("the whole video gets kept", keep.kept(id))
    jf.up = false
    val before = jf.asked
    val (c4, off) = get(local, "bytes=2000000-2000999")
    check("plays with no connection", c4 == 206 && off.contentEquals(body.copyOfRange(2000000, 2001000)))
    check("and without asking Jellyfin", jf.asked == before)
    check("the item is there for offline", keep.raw(id)?.optString("Name") == "Test")

    keep.done(id)
    check("watched: the copy goes", !keep.kept(id) && dir.resolve("boldly-videos").listFiles().orEmpty().isEmpty())

    // On mobile data, not allowed: only a little ahead is kept.
    jf.up = true
    android.net.ConnectivityManager.metered = true
    val big = ByteArray(80 * 1024 * 1024) { it.toByte() }
    val jf2 = Server(big)
    val id2 = "fedcba9876543210fedcba9876543210"
    val local2 = keep.url(JSONObject().put("Id", id2), jf2.url, emptyMap())
    get(local2, "bytes=0-1023")
    Thread.sleep(1500)
    val kept = dir.resolve("boldly-videos/$id2.part").length()
    check("mobile data: only a little ahead (${kept / 1024 / 1024} MB)", kept in 1..(60L * 1024 * 1024))

    keep.clear()
    check("unlinking clears everything", dir.resolve("boldly-videos").listFiles().orEmpty().isEmpty())
    jf.http.stop(0); jf2.http.stop(0)
    if (failed > 0) { println("$failed failed"); kotlin.system.exitProcess(1) }
    println("all passed")
    kotlin.system.exitProcess(0)
}
