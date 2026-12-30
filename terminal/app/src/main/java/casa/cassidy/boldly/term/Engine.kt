package casa.cassidy.boldly.term

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.LocalServerSocket
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Boldly's engine, reached over a bound Messenger service in the Boldly app.
 * One JSON request in, one JSON reply out. Terminal never decides anything
 * here: Boldly runs the capability and draws any approval.
 */
object Engine {
    const val PKG = "casa.cassidy.boldly"
    const val ACTION = "casa.cassidy.boldly.ENGINE"
    /** The oldest engine protocol Terminal understands. */
    const val NEED = 1

    private lateinit var app: Context
    private val thread = HandlerThread("engine").apply { start() }
    private val pending = ConcurrentHashMap<Int, LinkedBlockingQueue<JSONObject>>()
    private val ids = AtomicInteger()
    @Volatile private var remote: Messenger? = null
    @Volatile private var version = 0
    private val bound = Object()

    // Only Boldly's answers get in (same key); anything else is dropped unread.
    private val replies = guarded(Messenger(object : Handler(thread.looper) {
        override fun handleMessage(m: Message) {
            runCatching {
                val id = m.data.getInt("id")
                val json = m.data.getString("json") ?: "{}"
                pending.remove(id)?.offer(runCatching { JSONObject(json) }.getOrElse { JSONObject().put("ok", false).put("error", "Boldly sent something unreadable") })
            }
        }
    })) { uid -> app.packageManager.checkSignatures(Process.myUid(), uid) == android.content.pm.PackageManager.SIGNATURE_MATCH }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(n: ComponentName, b: IBinder) { remote = Messenger(b); synchronized(bound) { bound.notifyAll() } }
        override fun onServiceDisconnected(n: ComponentName) { remote = null; version = 0 }
    }

    fun init(c: Context) { app = c.applicationContext }

    private fun intent() = Intent(ACTION).setPackage(PKG)

    val installed get() = app.packageManager.resolveService(intent(), 0) != null

    /** Sends one request and waits for Boldly's answer. Call off the main thread. */
    fun ask(req: JSONObject, wait: Long = 10_000): JSONObject {
        if (!installed) return JSONObject().put("ok", false).put("missing", true)
        val m = connect() ?: return JSONObject().put("ok", false).put("error", "Boldly didn't answer. Open Boldly once, then try again")
        if (version == 0) {
            val hello = send(m, JSONObject().put("op", "hello"), 5_000)
            version = hello.optInt("engine", 0)
        }
        if (version < NEED) return JSONObject().put("ok", false).put("old", true)
        return send(m, req, wait)
    }

    /** Opens Terminal's editor on one of Boldly's apps, for `boldly edit`. */
    fun edit(name: String): JSONObject {
        app.startActivity(Intent(app, EditActivity::class.java).putExtra("app", name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return JSONObject().put("ok", true)
    }

    /** `boldly plugin ...`: the scripts in ~/boldly/plugins, run here; turning one on is Boldly's. */
    fun plugin(req: JSONObject): JSONObject {
        val name = req.optString("name")
        val ok = JSONObject().put("ok", true)
        fun no(e: String) = JSONObject().put("ok", false).put("error", e)
        return when (req.optString("op")) {
            "plugin.list" -> Scripts.listing().put("ok", true).put("dir", Scripts.dir.path)
            "plugin.new" -> Scripts.create(name)?.let { no(it) } ?: ok.put("path", Scripts.file(name)!!.path)
            "plugin.edit" -> if (Scripts.file(name)?.exists() == true) {
                app.startActivity(Intent(app, EditActivity::class.java).putExtra("plugin", name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); ok
            } else no("No plugin called $name. Make one: boldly plugin new $name")
            "plugin.check" -> Scripts.check(name)?.let { no(it) } ?: ok.put("manifest", Scripts.manifest(name).out)
            "plugin.try" -> try { ok.put("result", Scripts.call(name, req.optString("verb"), req.optJSONObject("params") ?: JSONObject())) }
                catch (e: Scripts.Away) { no("away") } catch (e: Exception) { no(e.message ?: "it failed") }
            // Boldly shows the script and its verbs and asks; a changed script goes off until looked at again.
            "plugin.on" -> Scripts.check(name)?.let { no(it) } ?: ask(JSONObject().put("op", "allow").put("source", "terminal").put("plugin", name).put("hash", Scripts.hash(name)).put("cause", "terminal"), 180_000)
            else -> no("unknown plugin command")
        }
    }

    /** `mac`, `mac claude`, `mac uptime`: open a tab on the computer, or run one thing there. */
    fun place(word: String, command: String): JSONObject {
        val p = Places.byWord(app, word) ?: return JSONObject().put("ok", false).put("error", "No computer called $word. Add it on the start screen")
        if (command.isEmpty() || command == "claude") {
            app.startActivity(Intent(app, ShellActivity::class.java).putExtra("place", p.id).putExtra("claude", command == "claude").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK))
            return JSONObject().put("ok", true)
        }
        var place = p
        var r = Sessions.run(place, command)
        if (r == null && Native.error().startsWith("unknown ") && p.hostKey.isEmpty() && Tail.tailnet(p.host)) {
            place = p.copy(hostKey = Native.error().removePrefix("unknown ")); Places.put(app, place)
            r = Sessions.run(place, command)
        }
        if (r == null) return JSONObject().put("ok", false).put("error", Tail.why(app, place, Native.error()))
        return JSONObject().put("ok", true).put("code", r.first).put("out", r.second)
    }

    /** Each step of reaching Boldly, for `boldly doctor`. */
    fun doctor(): JSONObject {
        val steps = org.json.JSONArray()
        fun step(name: String, ok: Boolean, detail: String) { steps.put(JSONObject().put("step", name).put("ok", ok).put("detail", detail)) }
        val info = runCatching { app.packageManager.getPackageInfo(PKG, 0) }.getOrNull()
        step("Boldly installed", info != null, info?.let { "version ${it.versionName}" } ?: "not found (or hidden from Terminal)")
        if (info == null) return JSONObject().put("ok", true).put("steps", steps)
        val svc = app.packageManager.resolveService(intent(), 0)
        step("Engine service", svc != null, svc?.serviceInfo?.let { "${it.name}, exported ${it.exported}" } ?: "this Boldly has no engine: update Boldly")
        if (svc == null) return JSONObject().put("ok", true).put("steps", steps)
        val m = connect()
        step("Connected", m != null, if (m != null) "bound" else "Boldly didn't let Terminal connect. Open Boldly once, then try again")
        if (m == null) return JSONObject().put("ok", true).put("steps", steps)
        val hello = send(m, JSONObject().put("op", "hello"), 5_000)
        val v = hello.optInt("engine", 0)
        step("Hello", v >= NEED, if (v > 0) "engine $v, Boldly ${hello.optString("version")}" else "no answer: ${hello.optString("error", hello.toString())}")
        if (v < NEED) return JSONObject().put("ok", true).put("steps", steps)
        version = v
        val list = send(m, JSONObject().put("op", "list"), 10_000)
        val n = list.optJSONArray("caps")?.length()
        step("Capabilities", n != null, if (n != null) "$n listed" else list.optString("error", list.toString()))
        return JSONObject().put("ok", true).put("steps", steps)
    }

    private fun connect(): Messenger? {
        remote?.let { return it }
        synchronized(bound) {
            if (remote == null) {
                // Boldly's approval card needs leave to open over Terminal on Android 14 and later.
                val flags = Context.BIND_AUTO_CREATE or (if (android.os.Build.VERSION.SDK_INT >= 34) Context.BIND_ALLOW_ACTIVITY_STARTS else 0)
                if (!app.bindService(intent(), conn, flags)) return null
                bound.wait(5_000)
            }
        }
        return remote
    }

    private fun send(m: Messenger, req: JSONObject, wait: Long): JSONObject {
        val id = ids.incrementAndGet()
        val q = LinkedBlockingQueue<JSONObject>(1)
        pending[id] = q
        val msg = Message.obtain().apply { data = Bundle().apply { putInt("id", id); putString("json", req.toString()) }; replyTo = replies }
        runCatching { m.send(msg) }.onFailure { pending.remove(id); remote = null; return JSONObject().put("ok", false).put("error", "Lost Boldly. Try again") }
        return q.poll(wait, TimeUnit.MILLISECONDS) ?: JSONObject().put("ok", false).put("error", "Boldly took too long to answer").also { pending.remove(id) }
    }
}

/**
 * The `boldly` command's way in: an abstract socket only this app's own
 * processes may use. Each connection is one JSON line in, one line out,
 * relayed to the engine.
 */
object Bridge {
    val name = "boldly.term." + java.util.UUID.randomUUID().toString().take(12)

    fun start() {
        val server = LocalServerSocket(name)
        Thread({
            while (true) {
                val s = server.accept()
                Thread({
                    s.use {
                        if (it.peerCredentials.uid != Process.myUid()) return@use
                        val line = it.inputStream.bufferedReader().readLine() ?: return@use
                        val req = runCatching { JSONObject(line) }.getOrNull()
                        val out = if (req == null) JSONObject().put("ok", false).put("error", "bad request")
                            else if (req.optString("op") == "doctor") Engine.doctor()
                            else if (req.optString("op") == "ui.edit") Engine.edit(req.optString("app"))
                            else if (req.optString("op").startsWith("plugin.")) Engine.plugin(req)
                            else if (req.optString("op") == "place") Engine.place(req.optString("name"), req.optString("command"))
                            else Engine.ask(req, if (req.optString("op") in setOf("run", "fwrite", "fundo", "save", "write", "undo", "restore", "copy")) 180_000 else 10_000)
                        it.outputStream.write((out.toString() + "\n").toByteArray())
                        it.outputStream.flush()
                    }
                }, "bridge-conn").start()
            }
        }, "bridge").apply { isDaemon = true; start() }
    }
}
