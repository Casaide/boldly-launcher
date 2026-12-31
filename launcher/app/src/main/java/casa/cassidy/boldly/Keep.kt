package casa.cassidy.boldly

import android.content.Context
import android.net.ConnectivityManager
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

// A copy of each video on the phone, filled as it plays, so playing carries
// on when the connection drops. The player asks a small server on the phone
// itself (127.0.0.1, with a secret in the address) for the video: what is
// kept comes from the copy, the rest from Jellyfin and is kept on the way.
// On Wi-Fi the whole video is filled ahead; on mobile data only a little
// ahead of where you are, unless mobile is allowed. A watched video's copy
// is deleted, space is capped (oldest first) and a nearly full phone is
// never filled. Only videos Android plays as they are; converted ones stream.
class Keep private constructor(private val context: Context) {
    companion object {
        @Volatile private var one: Keep? = null
        fun of(context: Context) = one ?: synchronized(this) { one ?: Keep(context.applicationContext).also { one = it } }
        private const val GB = 1024L * 1024 * 1024
        private const val AHEAD = 48L * 1024 * 1024 // on mobile data: this far past where it plays
    }

    // From player.cue's offline part.
    @Volatile var on = true
    @Volatile var mobile = false
    @Volatile var space = 5 * GB

    private val dir get() = File(context.getExternalCacheDir() ?: context.cacheDir, "boldly-videos").apply { mkdirs() }
    private val secret = java.util.UUID.randomUUID().toString().replace("-", "")
    private val pool = Executors.newCachedThreadPool()
    private var server: ServerSocket? = null
    private val upstream = ConcurrentHashMap<String, Pair<String, Map<String, String>>>()
    private val filling = ConcurrentHashMap<String, Thread>()
    private val reading = ConcurrentHashMap<String, Long>() // where the player last asked, per video
    private val lock = Object()

    private fun data(id: String) = File(dir, "$id.part")
    private fun meta(id: String) = File(dir, "$id.json")
    private fun info(id: String): JSONObject? = runCatching { JSONObject(meta(id).readText()) }.getOrNull()

    fun kept(id: String) = info(id)?.let { it.optLong("total") > 0 && data(id).length() >= it.optLong("total") } == true

    // The item as Jellyfin last described it, for playing with no connection.
    fun raw(id: String): JSONObject? = info(id)?.optJSONObject("raw")

    // The address the player uses for this item: the phone's own server.
    fun url(o: JSONObject, from: String, headers: Map<String, String>): String {
        val id = o.getString("Id")
        upstream[id] = from to headers
        val m = info(id) ?: JSONObject()
        m.put("raw", o).put("at", System.currentTimeMillis())
        meta(id).writeText(m.toString())
        return "http://127.0.0.1:${start()}/v/$id?k=$secret"
    }

    // Watched to the end: the copy isn't needed any more.
    fun done(id: String) { filling.remove(id)?.interrupt(); data(id).delete(); meta(id).delete() }

    fun clear() { filling.values.forEach { it.interrupt() }; filling.clear(); dir.listFiles()?.forEach { it.delete() } }

    @Synchronized private fun start(): Int {
        server?.let { if (!it.isClosed) return it.localPort }
        val s = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        server = s
        Thread({ while (!s.isClosed) runCatching { val c = s.accept(); pool.execute { serve(c) } } }, "boldly-keep").apply { isDaemon = true; start() }
        return s.localPort
    }

    // ---- Answering the player ----------------------------------------------------------

    private fun serve(c: Socket) = c.use { sock ->
        val inp = sock.getInputStream(); val out = sock.getOutputStream()
        val lines = head(inp)
        val first = lines.firstOrNull()?.split(' ') ?: return
        val path = first.getOrNull(1) ?: return
        val id = Regex("^/v/([0-9a-fA-F-]{8,64})\\?k=(\\w+)$").find(path)?.groupValues?.takeIf { it[2] == secret }?.get(1)
            ?: return out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
        val m = info(id) ?: return
        var total = m.optLong("total")
        var type = m.optString("type", "video/mp4")
        if (total <= 0) {
            // First time: ask Jellyfin how big it is.
            val (t, ty) = size(id) ?: return out.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".toByteArray())
            total = t; type = ty
            m.put("total", total).put("type", type); meta(id).writeText(m.toString())
        }
        val range = lines.firstOrNull { it.startsWith("range:", true) }?.substringAfter('=')?.trim()
        val s = range?.substringBefore('-')?.toLongOrNull() ?: 0L
        val e = range?.substringAfter('-', "")?.toLongOrNull()?.coerceAtMost(total - 1) ?: (total - 1)
        if (s >= total) return out.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$total\r\nContent-Length: 0\r\n\r\n".toByteArray())
        val status = if (range != null) "206 Partial Content" else "200 OK"
        out.write(("HTTP/1.1 $status\r\nContent-Type: $type\r\nAccept-Ranges: bytes\r\nContent-Length: ${e - s + 1}\r\n" +
            (if (range != null) "Content-Range: bytes $s-$e/$total\r\n" else "") + "Connection: close\r\n\r\n").toByteArray())
        if (first[0] == "HEAD") return
        reading[id] = s
        fill(id, total)
        send(id, s, e, total, out)
    }

    private fun head(inp: InputStream): List<String> {
        val b = StringBuilder(); val lines = ArrayList<String>()
        while (true) {
            val ch = inp.read(); if (ch < 0) break
            if (ch == '\n'.code) { val l = b.toString().trimEnd('\r'); if (l.isEmpty()) break; lines.add(l); b.setLength(0) } else b.append(ch.toChar())
            if (b.length > 8192) break
        }
        return lines
    }

    private fun send(id: String, from: Long, to: Long, total: Long, out: OutputStream) {
        var pos = from
        val buf = ByteArray(64 * 1024)
        RandomAccessFile(data(id).apply { if (!exists()) createNewFile() }, "r").use { f ->
            while (pos <= to) {
                reading[id] = pos
                val have = data(id).length()
                if (pos < have) {
                    f.seek(pos)
                    val n = f.read(buf, 0, minOf(buf.size.toLong(), have - pos, to - pos + 1).toInt())
                    if (n <= 0) break
                    out.write(buf, 0, n); pos += n
                } else if (filling.containsKey(id) && pos - have < 16L * 1024 * 1024) {
                    synchronized(lock) { lock.wait(500) }
                } else {
                    // Far ahead of the copy (a jump), or nothing filling it: straight from Jellyfin.
                    passThrough(id, pos, to, out); return
                }
            }
        }
    }

    private fun open(id: String, from: Long, to: Long? = null): HttpURLConnection? {
        val (u, h) = upstream[id] ?: return null
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 20000
        h.forEach { (k, v) -> c.setRequestProperty(k, v) }
        c.setRequestProperty("Range", "bytes=$from-${to ?: ""}")
        return c
    }

    private fun size(id: String): Pair<Long, String>? = runCatching {
        val c = open(id, 0, 0) ?: return null
        try {
            if (c.responseCode !in 200..299) return null
            val total = c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: c.contentLengthLong
            if (total <= 0) null else total to (c.contentType ?: "video/mp4")
        } finally { c.disconnect() }
    }.getOrNull()

    private fun passThrough(id: String, from: Long, to: Long, out: OutputStream) {
        val c = open(id, from, to) ?: return
        try { c.inputStream.use { it.copyTo(out, 64 * 1024) } } finally { c.disconnect() }
    }

    // ---- Filling the copy ----------------------------------------------------------------

    private fun metered() = (context.getSystemService(ConnectivityManager::class.java))?.isActiveNetworkMetered != false

    private fun fill(id: String, total: Long) {
        if (!on || data(id).length() >= total || filling.containsKey(id)) return
        if (!room(id, total - data(id).length())) return
        val t = Thread({
            try {
                var have = data(id).length()
                while (have < total && !Thread.currentThread().isInterrupted) {
                    // On mobile data (unless allowed): only a little ahead of where it plays.
                    if (metered() && !mobile && have > (reading[id] ?: 0L) + AHEAD) { Thread.sleep(1000); continue }
                    val c = open(id, have) ?: break
                    try {
                        if (c.responseCode != 206 && !(c.responseCode == 200 && have == 0L)) break
                        java.io.FileOutputStream(data(id), true).use { w ->
                            c.inputStream.use { r ->
                                val buf = ByteArray(256 * 1024)
                                while (true) {
                                    if (Thread.currentThread().isInterrupted) return@Thread
                                    if (metered() && !mobile && have > (reading[id] ?: 0L) + AHEAD) break
                                    val n = r.read(buf); if (n < 0) break
                                    w.write(buf, 0, n); have += n
                                    synchronized(lock) { lock.notifyAll() }
                                }
                            }
                        }
                    } finally { c.disconnect() }
                }
            } catch (_: Exception) {
                // Connection lost: what's kept stays; the next play carries on filling.
            } finally { filling.remove(id); synchronized(lock) { lock.notifyAll() } }
        }, "boldly-keep-fill")
        filling[id] = t
        t.start()
    }

    // Room for more without passing the cap or leaving the phone short: the
    // oldest copies (not this one) go first.
    private fun room(id: String, need: Long): Boolean {
        val reserve = 2 * GB
        val others = dir.listFiles { f -> f.name.endsWith(".json") && f.name != "$id.json" }.orEmpty()
            .sortedBy { runCatching { JSONObject(it.readText()).optLong("at") }.getOrDefault(0L) }.toMutableList()
        fun used() = dir.listFiles()?.sumOf { it.length() } ?: 0L
        while ((used() + need > space || dir.usableSpace - need < reserve) && others.isNotEmpty()) {
            val old = others.removeAt(0).nameWithoutExtension
            if (filling.containsKey(old)) continue
            data(old).delete(); meta(old).delete()
        }
        return used() + need <= space && dir.usableSpace - need >= reserve
    }
}
