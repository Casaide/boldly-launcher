package casa.cassidy.boldly.link

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

// One Nostr relay, while Boldly is on screen: a subscription to the gift
// wraps (kind 1059) that name our key, from `since` on, handed to `onWrap`,
// and a way to publish. It connects again (5 s, 15 s, 60 s apart) until
// stopped. Plain JVM, no Android, so it is checked on a desktop
// (boldly/test/link). Each relay has a thread of its own.
internal class Relay(
    val url: String,
    private val pub: String,
    private val since: Long,
    private val onWrap: (JSONObject) -> Unit,
) : Runnable {
    @Volatile private var socket: WebSocket? = null
    @Volatile private var stopped = false
    @Volatile var caughtUp = false
        private set
    private val waiting = Object()
    // Wraps are handled on a thread of their own, so an answer published
    // from onWrap can hear its OK on this connection.
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "relay work").apply { isDaemon = true } }
    private val oks = ConcurrentHashMap<String, Pair<CountDownLatch, BooleanArray>>()

    fun start() = Thread(this, "relay $url").apply { isDaemon = true }.start()

    override fun run() {
        var attempt = 0
        while (!stopped) {
            try {
                val fresh = WebSocket.open(url, TIMEOUT)
                if (stopped) { fresh.close(); break }
                socket = fresh
                val filter = JSONObject().put("kinds", JSONArray().put(Gift.WRAP)).put("#p", JSONArray().put(pub)).put("since", since)
                fresh.send(JSONArray().put("REQ").put("boldly").put(filter).toString())
                attempt = 0
                fresh.read(object : WebSocket.Listener {
                    override fun onText(text: String) = handle(text)
                    override fun onPong() {}
                })
            } catch (e: Throwable) {
                // Gone or never there: tried again below.
            }
            socket?.close()
            socket = null
            caughtUp = false
            if (stopped) break
            synchronized(waiting) { waiting.wait(RETRY[minOf(attempt++, RETRY.size - 1)]) }
        }
    }

    private fun handle(text: String) {
        val m = runCatching { JSONArray(text) }.getOrNull() ?: return
        when (m.optString(0)) {
            "EVENT" -> m.optJSONObject(2)?.takeIf { it.optInt("kind") == Gift.WRAP }?.let { wrap -> worker.execute { runCatching { onWrap(wrap) } } }
            "EOSE" -> caughtUp = true
            "OK" -> oks.remove(m.optString(1))?.let { (latch, ok) -> ok[0] = m.optBoolean(2); latch.countDown() }
        }
    }

    // Publish on this connection; true once the relay said OK.
    fun publish(event: Event, timeoutMs: Long = 10_000): Boolean {
        val open = socket ?: return false
        val latch = CountDownLatch(1)
        val ok = BooleanArray(1)
        oks[event.id] = latch to ok
        return try {
            open.send(JSONArray().put("EVENT").put(JSONObject(event.json())).toString())
            latch.await(timeoutMs, TimeUnit.MILLISECONDS) && ok[0]
        } catch (e: Throwable) {
            false
        } finally {
            oks.remove(event.id)
        }
    }

    fun stop() {
        stopped = true
        worker.shutdown()
        socket?.close()
        synchronized(waiting) { waiting.notifyAll() }
    }

    companion object {
        const val TIMEOUT = 15_000
        private val RETRY = longArrayOf(5_000, 15_000, 60_000)

        // Publish once on a connection of its own: for pairing, and for a
        // reply when the relay isn't open. True once it said OK.
        fun publishOnce(url: String, event: Event, timeoutMs: Long = 15_000): Boolean {
            val socket = runCatching { WebSocket.open(url, TIMEOUT) }.getOrNull() ?: return false
            val latch = CountDownLatch(1)
            val ok = BooleanArray(1)
            val reader = Thread {
                runCatching {
                    socket.read(object : WebSocket.Listener {
                        override fun onText(text: String) {
                            val m = runCatching { JSONArray(text) }.getOrNull() ?: return
                            if (m.optString(0) == "OK" && m.optString(1) == event.id) { ok[0] = m.optBoolean(2); latch.countDown() }
                        }
                        override fun onPong() {}
                    })
                }
                latch.countDown()
            }.apply { isDaemon = true; start() }
            return try {
                socket.send(JSONArray().put("EVENT").put(JSONObject(event.json())).toString())
                latch.await(timeoutMs, TimeUnit.MILLISECONDS) && ok[0]
            } catch (e: Throwable) {
                false
            } finally {
                socket.close()
                reader.interrupt()
            }
        }
    }
}
