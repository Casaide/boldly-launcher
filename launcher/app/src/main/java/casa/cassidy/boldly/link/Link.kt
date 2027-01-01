package casa.cassidy.boldly.link

import android.content.Context
import android.os.Handler
import android.os.Looper
import casa.cassidy.boldly.Folder
import casa.cassidy.boldly.HomeActivity
import casa.cassidy.boldly.MenuItem
import casa.cassidy.boldly.Swap
import org.json.JSONArray
import java.io.File
import java.util.concurrent.Executors

// Boldly's link with Claude over Nostr, the way ekho and anypath machines
// talk: sealed, signed messages through public relays, opened only here.
// Listening costs nothing while Boldly is off screen: there is no service
// and no socket then. On resume it opens one socket per relay (two at most),
// catches up on what came while away, and stays open until pause.
internal object Link {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { Thread(it, "link").apply { isDaemon = true } }
    private var relays: List<Relay> = emptyList()
    // The home screen our menu lines are on: Android can make a new one, whose menu has none yet.
    private var hooked = java.lang.ref.WeakReference<HomeActivity>(null)
    // At most so many senders linked at once (the cloud, a Mac, ...), and relays listened on.
    const val MOST = 3
    private const val RELAYS = 3

    private fun prefs(context: Context) = context.getSharedPreferences("link", Context.MODE_PRIVATE)

    // Everyone linked, in the order they were linked.
    // (59af646 kept one, as "peer": it is read as the first.)
    fun peers(context: Context): List<Courier.Peer> {
        val p = prefs(context)
        val list = p.getString("peers", null) ?: p.getString("peer", null)?.let { "[$it]" } ?: return emptyList()
        return runCatching { JSONArray(list).let { a -> (0 until a.length()).map { Courier.Peer.from(a.getJSONObject(it)) } } }.getOrDefault(emptyList())
    }

    private fun keep(context: Context, peers: List<Courier.Peer>) =
        prefs(context).edit().putString("peers", JSONArray(peers.map { it.json() }).toString()).remove("peer").apply()

    // Boldly's own key, as Nostr apps show it, to compare with the machine's screen.
    fun ours(context: Context): String = Npub.short(Hex.of(Schnorr.publicKey(Keys.secret(context))))

    // Sends the sealed hello to the machine's relays. Linked once one took it;
    // linking the same machine again only updates it.
    fun pair(context: Context, peer: Courier.Peer, done: (Boolean) -> Unit) = io.execute {
        val app = context.applicationContext
        val others = peers(app).filter { it.key != peer.key }
        if (others.size >= MOST) { main.post { done(false) }; return@execute }
        val secret = Keys.secret(app)
        val hello = Courier.hello(secret, peer, "Boldly", now())
        val ok = peer.relays.take(2).map { url -> Relay.publishOnce(url, hello) }.any { it }
        if (ok) {
            keep(app, others + peer)
            if (!prefs(app).contains("since")) prefs(app).edit().putLong("since", now()).apply()
        }
        main.post { done(ok) }
    }

    // Stops one sender. With nobody left, Boldly's key goes too.
    fun unlink(context: Context, peer: Courier.Peer) = io.execute {
        stop()
        val left = peers(context).filter { it.key != peer.key }
        keep(context, left)
        val memory = context.getSharedPreferences("link-memory", Context.MODE_PRIVATE)
        memory.edit().apply { memory.all.keys.filter { it.startsWith(peer.key + "/") }.forEach { remove(it) } }.apply()
        if (left.isEmpty()) {
            prefs(context).edit().clear().apply()
            Keys.forget(context)
        }
    }

    fun resume(home: HomeActivity) {
        if (hooked.get() !== home) {
            hooked = java.lang.ref.WeakReference(home)
            // One line for each one linked, by name, then one to link another.
            for (i in 0 until MOST) home.homeMenuExtras += { peers(home).getOrNull(i)?.let { p -> MenuItem("Linked with ${p.name.ifEmpty { "your computer" }} · Stop") { unlink(home.applicationContext, p) } } }
            home.homeMenuExtras += { if (peers(home).size < MOST) MenuItem("Link with your computer") { home.startActivity(android.content.Intent(home, LinkActivity::class.java)) } else null }
        }
        io.execute { start(home) }
    }

    fun pause() = io.execute { stop() }

    private fun start(home: HomeActivity) {
        stop()
        val app = home.applicationContext
        val peers = peers(app).ifEmpty { return }
        val secret = Keys.secret(app)
        val folder = Folder(app)
        val couriers = peers.map { p -> Courier(secret, p, launcher(home, folder, p.name.ifEmpty { "Your computer" }), memory(app, p.key), ::send) }
        // Wraps are dated up to two days back, so ask from two days (and an
        // hour) before the last time we listened; ids already taken are skipped.
        val since = prefs(app).getLong("since", now()) - 2 * 86_400 - 3_600
        prefs(app).edit().putLong("since", now()).apply()
        val pub = Hex.of(Schnorr.publicKey(secret))
        val urls = peers.flatMap { it.relays.take(2) }.distinct().take(RELAYS)
        relays = urls.map { url -> Relay(url, pub, since) { wrap -> couriers.any { it.take(wrap) } }.also { it.start() } }
    }

    private fun stop() {
        relays.forEach { it.stop() }
        relays = emptyList()
    }

    private fun send(event: Event): Boolean {
        val open = relays
        if (open.any { it.publish(event) }) return true
        return open.any { Relay.publishOnce(it.url, event) }
    }

    private fun launcher(home: HomeActivity, folder: Folder, by: String) = object : Courier.Home {
        override fun files(text: String) = Swap.read("", text).files
        override fun apply(files: Map<String, String>): Map<String, String?> {
            val status = File(folder.dir, "status.json")
            val before = status.lastModified()
            val result = folder.applyAll(files)
            val used = result.values.count { it == null }
            if (used > 0) {
                main.post { home.changed(used, by) }
                // Home reloads and writes status.json; give it a moment so the answer carries it.
                val until = System.currentTimeMillis() + 2_000
                while (status.lastModified() == before && System.currentTimeMillis() < until) Thread.sleep(50)
            }
            return result
        }
        override fun setup() = Swap.setup(folder.dir)
        override fun status() = File(folder.dir, "status.json").takeIf { it.exists() }?.readText() ?: "{}"
    }

    // Each sender's own: what it sent that was taken, and when each file last changed.
    private fun memory(context: Context, peer: String) = object : Courier.Memory {
        val p = context.getSharedPreferences("link-memory", Context.MODE_PRIVATE)
        // Unprefixed: kept by 59af646, which had one sender.
        override fun get(key: String) = p.getString("$peer/$key", null) ?: p.getString(key, null)
        override fun put(key: String, value: String) { p.edit().putString("$peer/$key", value).apply() }
    }

    private fun now() = System.currentTimeMillis() / 1000
}
