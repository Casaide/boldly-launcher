package casa.cassidy.boldly.term

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Tailscale, the happy path to a computer: the tailnet already proves which
 * machine is which, so names work anywhere and the first key is trusted.
 */
object Tail {
    const val pkg = "com.tailscale.ipn"

    /** A Tailscale check link the computer sent while signing in, until it's used. */
    @Volatile var link = ""
    var onLink: (() -> Unit)? = null

    /** Is a VPN (Tailscale, normally) up on the phone right now? */
    fun on(c: Context): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }

    fun installed(c: Context) = c.packageManager.getLaunchIntentForPackage(pkg) != null

    /** Opens Tailscale, or its store page if it isn't installed. */
    fun open(c: Context) {
        val i = c.packageManager.getLaunchIntentForPackage(pkg)
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg"))
        c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** On the tailnet: a MagicDNS name or an address in 100.64.0.0/10. Blocks to resolve. */
    fun tailnet(host: String): Boolean {
        if (host.endsWith(".ts.net") || host.endsWith(".ts.net.")) return true
        val a = runCatching { InetAddress.getByName(host) }.getOrNull() as? Inet4Address ?: return false
        val b = a.address
        return (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64
    }

    /** Watches for a check link while a sign-in runs. */
    fun <T> watching(work: () -> T): T {
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val t = Thread {
            while (!done.get()) {
                val b = Native.banner()
                Regex("""https://\S+""").find(b)?.let { link = it.value; onLink?.invoke() }
                Thread.sleep(300)
            }
        }.apply { isDaemon = true; start() }
        try { return work() } finally { done.set(true); t.join(500); if (link.isNotEmpty()) { link = ""; onLink?.invoke() } }
    }

    /** Why a computer couldn't be reached, in plain words. */
    fun why(c: Context, p: Place, err: String) = when {
        err.startsWith("unknown ") -> "${p.name} is new to this phone. Open it from the start screen once to check its key"
        err.contains("changed") -> "${p.name}'s key changed. If you didn't reinstall it, don't connect"
        err.contains("unable to authenticate") -> if (p.kind == "mac") "${p.name} didn't let this phone in. Run the Mac line from Add a computer on it" else "${p.name} didn't let this phone in. Run sudo tailscale set --ssh on it"
        err.contains("refused") -> if (p.kind == "mac") "Nothing answered on ${p.name}. Is Remote Login on? (the Mac line turns it on)" else "Nothing answered on ${p.name}. Run sudo tailscale set --ssh on it"
        (err.contains("no such host") || err.contains("timeout") || err.contains("unreachable")) && !on(c) -> "Tailscale is off on this phone"
        err.contains("no such host") -> "Couldn't find ${p.host}. Try its 100.x address from the Tailscale app"
        err.contains("timeout") || err.contains("unreachable") -> "Couldn't reach ${p.name}. Is it awake and on Tailscale?"
        else -> err
    }

    class Peer(val name: String, val host: String, val ip: String, val kind: String, val online: Boolean)

    /** The other computers on the tailnet, as one already reached sees them. */
    fun peers(via: Place): List<Peer> {
        val cmd = "PATH=\$PATH:/usr/local/bin:/opt/homebrew/bin; t=\$(command -v tailscale || echo /Applications/Tailscale.app/Contents/MacOS/Tailscale); \"\$t\" status --json"
        val (code, out) = Sessions.run(via, cmd) ?: return emptyList()
        if (code != 0) return emptyList()
        val j = runCatching { JSONObject(out) }.getOrNull() ?: return emptyList()
        val all = mutableListOf<JSONObject>()
        j.optJSONObject("Self")?.let { all.add(it) }
        j.optJSONObject("Peer")?.let { p -> p.keys().forEach { all.add(p.getJSONObject(it)) } }
        return all.mapNotNull { o ->
            val kind = when (o.optString("OS")) { "macOS" -> "mac"; "linux" -> "linux"; else -> return@mapNotNull null }
            Peer(o.optString("HostName"), o.optString("DNSName").trimEnd('.').substringBefore('.'), o.optJSONArray("TailscaleIPs")?.optString(0) ?: "", kind, o.optBoolean("Online"))
        }
    }

    /** The name a computer answers to in the shell: "Studio Mac" is studio-mac. */
    fun word(name: String) = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    /** One shell command per computer: mac, mac claude, mac uptime. */
    fun writeCommands(c: Context) {
        val lines = Places.all(c).map { Tail.word(it.name) }.filter { it.isNotEmpty() }.distinct()
            .joinToString("\n") { "$it() { boldly place $it \"\$@\"; }" }
        File(Sessions.home, ".places.sh").writeText(lines + "\n")
    }
}
