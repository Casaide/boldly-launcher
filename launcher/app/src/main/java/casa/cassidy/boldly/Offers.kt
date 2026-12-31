package casa.cassidy.boldly

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Other apps' capabilities (Casaide/boldly docs/android.md, android-
// capabilities): apps that export a service with the action
// casa.cassidy.boldly.CAPABILITIES and a boldly.json file. Each app is off
// until the person turns it on after seeing its certificate and every verb;
// a new certificate, or verbs added or changed, turns it off again. Its
// verbs are named <app>.<entity>.<verb> (ekho.lora.heard) and run over a
// Messenger bind, 30 s at most.
class Offers(private val context: Context) {
    // An app's own capabilities, or one plugin an app lists for others
    // (Terminal's scripts): plugin and hash are then set, and the plugin's
    // name goes in each call. problem: a plugin listed but unreadable.
    class Offer(val pkg: String, val label: String, val cert: String, val file: JSONObject, val plugin: String = "", val hash: String = "", val problem: String = "") {
        val key get() = if (plugin.isEmpty()) pkg else "$pkg/$plugin"
        val name: String get() = file.optJSONObject("manifest")?.optString("name")?.takeIf { Regex("[a-z][a-z0-9-]{0,30}").matches(it) }
            ?: plugin.lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').ifEmpty { null } ?: pkg.substringAfterLast('.').lowercase()
        val verbs: JSONObject get() = file.optJSONObject("manifest")?.optJSONObject("verbs") ?: JSONObject()
        // What the person saw: the certificate, the script's hash, and each verb's tier and role.
        val seal: String get() = cert + "|" + hash + "|" + verbs.keys().asSequence().sorted().joinToString(",") { k -> verbs.optJSONObject(k).let { "$k:${it?.optString("tier")}:${it?.optString("role")}" } }
    }

    private val prefs = context.getSharedPreferences("boldly-offers", Context.MODE_PRIVATE)
    @Volatile var found: List<Offer> = emptyList()
        private set
    // Plugins in the Boldly folder (Plugins.kt) are offers too, under one made-up package.
    val plugins = Plugins(context).apply { runCatching { watch { onChange?.invoke() } } }

    fun find(): List<Offer> {
        val pm = context.packageManager
        found = runCatching { pm.queryIntentServices(Intent(ACTION), PackageManager.GET_META_DATA) }.getOrDefault(emptyList()).flatMap { info ->
            val s = info.serviceInfo ?: return@flatMap emptyList()
            if (!s.exported || s.packageName == context.packageName) return@flatMap emptyList()
            val label = s.applicationInfo.loadLabel(pm).toString()
            // "list": the app lists plugins and says when the list changes.
            if (s.metaData?.getString(META) == "list") return@flatMap runCatching { listed(s.packageName, label) }.getOrDefault(emptyList())
            val res = s.metaData?.getInt(META, 0) ?: 0
            if (res == 0) return@flatMap emptyList()
            listOfNotNull(runCatching {
                val text = pm.getResourcesForApplication(s.applicationInfo).openRawResource(res).use { it.readBytes().decodeToString() }
                Offer(s.packageName, label, cert(s.packageName), JSONObject(text))
            }.getOrNull())
        } + runCatching { plugins.find() }.getOrDefault(emptyList())
        return found
    }

    // Someone to tell when an app's list of plugins changes.
    var onChange: (() -> Unit)? = null
    private val watching = HashSet<String>()

    // LIST (7) -> LISTED (8) {list: {plugins: [{boldly, name, manifest, hash}], problems: [{name, problem}]}}.
    // A manifest is the script's own output, CUE or JSON.
    private fun listed(pkg: String, label: String): List<Offer> {
        val data = ask(pkg, LIST, Bundle(), 10) ?: return emptyList()
        if (data.first != LISTED) return emptyList()
        val list = JSONObject(data.second.getString("list") ?: "{}")
        val cert = cert(pkg)
        watch(pkg)
        val ps = list.optJSONArray("plugins") ?: JSONArray()
        val out = (0 until ps.length()).mapNotNull { ps.optJSONObject(it) }.map { p ->
            val name = p.optString("name")
            runCatching { Offer(pkg, "$name in $label", cert, JSONObject().put("manifest", Cue.loose(p.optString("manifest"))), name, p.optString("hash")) }
                .getOrElse { e -> Offer(pkg, "$name in $label", cert, JSONObject(), name, p.optString("hash"), "its manifest doesn't read (${e.message})") }
        }
        val bad = list.optJSONArray("problems") ?: JSONArray()
        return out + (0 until bad.length()).mapNotNull { bad.optJSONObject(it) }.map { b -> Offer(pkg, "${b.optString("name")} in $label", cert, JSONObject(), b.optString("name"), "", b.optString("problem")) }
    }

    // WATCH plugins.changed: NEWS comes whenever the app's list changes.
    private fun watch(pkg: String) {
        if (!watching.add(pkg)) return
        main.post {
            send(pkg) { to ->
                to.send(Message.obtain(null, WATCH).apply {
                    data = Bundle().apply { putInt("id", 0); putString("event", "plugins.changed"); putString("verb", "plugins.changed") }
                    replyTo = replies
                })
            }
        }
    }

    // Someone to tell when an app's own event happens ("message.arrived").
    // The news carries nothing: the listener reads it back through a verb.
    private val heard = java.util.concurrent.ConcurrentHashMap<String, () -> Unit>()
    fun listen(o: Offer, event: String, f: () -> Unit) {
        heard["${o.pkg}|$event"] = f
        main.post {
            send(o.pkg) { to ->
                to.send(Message.obtain(null, WATCH).apply {
                    data = Bundle().apply { putInt("id", 0); putString("event", event); putString("verb", event) }
                    replyTo = replies
                })
            }
        }
    }

    // One question and its answer, from a worker thread.
    private fun ask(pkg: String, what: Int, b: Bundle, seconds: Long): Pair<Int, Bundle>? {
        if (Looper.myLooper() == Looper.getMainLooper()) return null
        val latch = CountDownLatch(1)
        var answer: Pair<Int, Bundle>? = null
        main.post {
            val id = next++
            synchronized(waiting) { waiting[id] = uid(pkg) to { w, d -> answer = w to d; latch.countDown() } }
            send(pkg) { to -> to.send(Message.obtain(null, what).apply { data = Bundle(b).apply { putInt("id", id) }; replyTo = replies }) }
        }
        latch.await(seconds, TimeUnit.SECONDS)
        return answer
    }

    fun on(o: Offer) = o.problem.isEmpty() && prefs.getString(o.key, null) == o.seal
    fun turnOn(o: Offer) = prefs.edit().putString(o.key, o.seal).apply()
    fun turnOff(o: Offer) = prefs.edit().remove(o.key).apply()
    // Ones the person hasn't been told about: each is said once, ever, and a
    // no (or no answer) isn't asked again. It stays under From your apps.
    // Plugins never: they come from the folder, put there on purpose.
    fun fresh() = found.filter { it.pkg != Plugins.PKG && it.problem.isEmpty() && !prefs.contains(it.key) && !prefs.getBoolean("told:${it.key}", false) }
    fun told(o: Offer) = prefs.edit().putBoolean("told:${o.key}", true).apply()
    // Was on once, but the app changed what it offers, its key or (a script) its hash.
    fun changed(o: Offer) = prefs.contains(o.key) && !on(o)
    fun byPlugin(pkg: String, plugin: String) = found.firstOrNull { it.pkg == pkg && it.plugin == plugin }

    // The verbs of every app that's on, as Boldly verbs.
    fun verbs(): List<Verb> = found.filter(::on).flatMap { o ->
        val glyphs = o.file.optJSONObject("glyphs") ?: JSONObject()
        o.verbs.keys().asSequence().mapNotNull { k ->
            val v = o.verbs.optJSONObject(k) ?: return@mapNotNull null
            val params = v.optJSONObject("params")?.let { p -> p.keys().asSequence().associateWith { p.optString(it) } }.orEmpty()
            val role = v.optString("role")
            Verb("${o.name}.$k", v.optString("title", k), if (role == "private") "act" else v.optString("tier", "read"),
                glyphs.optString(k, "app"), (v.optString("summary").ifEmpty { "From ${o.label}" }) + if (role == "private") " (your own messages)" else "",
                params, risky = role == "send" || v.optBoolean("confirm")) { p -> if (o.pkg == Plugins.PKG) plugins.run(o, k, p) else call(o, k, p) }
        }.toList()
    }

    fun offerOf(entity: String) = found.firstOrNull { it.name == entity && on(it) }

    // ---- The wire --------------------------------------------------------

    private val main = Handler(Looper.getMainLooper())
    private var next = 1
    // Each question waits under its id, with the uid of the app it went to:
    // only that app's answer may end it.
    private val waiting = HashMap<Int, Pair<Int, (Int, Bundle) -> Unit>>()
    private fun uid(pkg: String) = runCatching { context.packageManager.getPackageUid(pkg, 0) }.getOrDefault(-1)
    private val links = HashMap<String, Pair<ServiceConnection, Array<Messenger?>>>()
    private val queued = HashMap<String, MutableList<(Messenger) -> Unit>>()

    // Answers come back here from apps Boldly bound; any other sender is
    // dropped unread (see Guard.kt). The apps are other people's, so nothing
    // they send may throw on Boldly's main thread.
    private val bound = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    private val replies = guarded(Messenger(Handler(Looper.getMainLooper()) { m ->
        runCatching {
            if (m.what == NEWS) {
                val event = m.data?.getString("event").orEmpty()
                if (event.isEmpty() || event == "plugins.changed") onChange?.invoke()
                else context.packageManager.getPackagesForUid(m.sendingUid).orEmpty().forEach { pkg -> heard["$pkg|$event"]?.invoke() }
                return@runCatching
            }
            val id = m.data?.getInt("id") ?: 0
            val from = m.sendingUid
            synchronized(waiting) { waiting[id]?.takeIf { it.first == from }?.let { waiting.remove(id) } }?.second?.invoke(m.what, m.data ?: Bundle())
        }
        true
    })) { it in bound }

    // Runs on a worker thread; waits for the app's answer.
    private fun call(o: Offer, verb: String, params: JSONObject): Any? {
        if (Looper.myLooper() == Looper.getMainLooper()) throw Problem("Boldly can't ask ${o.label} from here")
        val latch = CountDownLatch(1)
        var what = 0; var data = Bundle()
        main.post {
            val id = next++
            synchronized(waiting) { waiting[id] = uid(o.pkg) to { w, b -> what = w; data = b; latch.countDown() } }
            send(o.pkg) { to ->
                to.send(Message.obtain(null, CALL).apply {
                    this.data = Bundle().apply { putInt("id", id); putString("verb", verb); putString("params", params.toString()); if (o.plugin.isNotEmpty()) putString("plugin", o.plugin) }
                    replyTo = replies
                })
            }
        }
        if (!latch.await(30, TimeUnit.SECONDS)) throw Problem("${o.label} didn't answer. Open ${o.label}, then try again.")
        return when (what) {
            RESULT -> data.getString("result")?.let { t -> runCatching { JSONObject(t) }.getOrElse { runCatching { org.json.JSONArray(t) }.getOrDefault(t) } }
            else -> throw Problem(when (data.getString("code")) {
                "away" -> "${o.label} is away. Open ${o.label}, then try again."
                "denied" -> "${o.label} said no: ${data.getString("text").orEmpty()}"
                "unknown" -> "${o.label} doesn't know $verb any more"
                else -> "${o.label}: ${data.getString("text") ?: "that didn't work"}"
            })
        }
    }

    private fun send(pkg: String, f: (Messenger) -> Unit) {
        val l = links[pkg]
        if (l == null) watching.remove(pkg)
        val to = l?.second?.get(0)
        if (to != null) { runCatching { f(to) }.onFailure { drop(pkg) }; return }
        queued.getOrPut(pkg) { mutableListOf() } += f
        if (l != null) return
        val box = arrayOfNulls<Messenger>(1)
        val conn = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName, b: IBinder) {
                box[0] = Messenger(b)
                queued.remove(pkg)?.forEach { q -> runCatching { q(box[0]!!) } }
            }
            override fun onServiceDisconnected(n: ComponentName) = drop(pkg)
            override fun onBindingDied(n: ComponentName) = drop(pkg)
        }
        links[pkg] = conn to box
        uid(pkg).takeIf { it >= 0 }?.let(bound::add)
        val ok = runCatching { context.bindService(Intent(ACTION).setPackage(pkg), conn, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        if (!ok) { drop(pkg) }
    }

    private fun drop(pkg: String) {
        links.remove(pkg)?.let { runCatching { context.unbindService(it.first) } }
        queued.remove(pkg)
    }

    private fun cert(pkg: String): String = runCatching {
        val signers = context.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners ?: return ""
        signers.joinToString(",") { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString(":") { "%02X".format(it) } }
    }.getOrDefault("")

    companion object {
        const val ACTION = "casa.cassidy.boldly.CAPABILITIES"
        const val META = "casa.cassidy.boldly.capabilities"
        const val CALL = 1; const val RESULT = 2; const val ERROR = 3; const val WATCH = 4; const val NEWS = 6
        const val LIST = 7; const val LISTED = 8
    }
}
