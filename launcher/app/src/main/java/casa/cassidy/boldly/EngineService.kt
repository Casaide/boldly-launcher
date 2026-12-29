package casa.cassidy.boldly

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

// Boldly's capabilities for Boldly's other apps (Terminal): any app may
// bind, but only calls from apps signed with Boldly's key are answered. One Bundle in, "json" holding
// {"op": hello|list|run|try, …} and an "id"; the answer goes to replyTo
// with the same id. Runs wait for the person's OK where they must, so each
// gets its own thread.
class EngineService : Service() {
    private lateinit var thread: HandlerThread
    private lateinit var messenger: Messenger
    private val work = Executors.newCachedThreadPool()

    override fun onCreate() {
        super.onCreate()
        val engine = Engine.of(this)
        val apps = MadeApps(this)
        val folder = Folder(this)
        thread = HandlerThread("boldly-engine").apply { start() }
        messenger = Messenger(object : Handler(thread.looper) {
            override fun handleMessage(m: Message) {
                val reply = m.replyTo ?: return
                val what = m.what
                val uid = m.sendingUid
                val data = m.data ?: Bundle()
                val id = data.get("id")
                fun answer(out: JSONObject) {
                    val b = Bundle().apply {
                        putString("json", out.toString())
                        when (id) { is Int -> putInt("id", id); is Long -> putLong("id", id); is String -> putString("id", id) }
                    }
                    runCatching { reply.send(Message.obtain(null, what).apply { this.data = b }) }
                }
                // Only Boldly's own apps, signed with the same key. A refusal says why.
                val who = runCatching { packageManager.getPackagesForUid(uid)?.joinToString() }.getOrNull() ?: "uid $uid"
                val sig = if (uid < 0) null else packageManager.checkSignatures(uid, android.os.Process.myUid())
                if (sig != android.content.pm.PackageManager.SIGNATURE_MATCH) {
                    android.util.Log.w("BoldlyEngine", "refused $who: signature check $sig")
                    answer(JSONObject().put("ok", false).put("refused", true).put("error",
                        if (sig == null) "Boldly couldn't tell which app asked, so it didn't answer"
                        else "Boldly only answers apps signed with its own key, and $who isn't (check $sig)"))
                    return
                }
                val req = runCatching { JSONObject(data.getString("json") ?: "{}") }.getOrElse { answer(JSONObject().put("ok", false).put("error", "Boldly couldn't read that request: ${it.message}")); return }
                work.execute {
                    val out = runCatching {
                        when (req.optString("op")) {
                            "hello" -> JSONObject().put("ok", true).put("engine", 1).put("version", packageManager.getPackageInfo(packageName, 0).versionName)
                            "list" -> JSONObject().put("ok", true).put("caps", engine.list())
                            "run" -> engine.run(req.optString("name", req.optString("verb")), req.optJSONObject("params") ?: JSONObject(), req.optString("cause", "terminal")).json()
                            "try" -> engine.tryIt(req.optString("name", req.optString("verb")), req.optJSONObject("params") ?: JSONObject(), "terminal").json()
                            // Yours, from Terminal: each change asks the person first.
                            "get" -> engine.routine(req.optString("name"))?.let { JSONObject().put("ok", true).put("routine", it) }
                                ?: JSONObject().put("ok", false).put("error", "There's no routine called ${req.optString("name")}")
                            "save" -> {
                                val steps = req.optJSONArray("steps") ?: JSONArray()
                                val title = req.optString("title").ifEmpty { req.optString("name") }
                                val bad = steps.list().filterIsInstance<JSONObject>().map { it.optString("call") }.filter { it.isNotEmpty() && engine.verb(it) == null && engine.routine(it) == null }
                                val name = req.optString("name").ifEmpty { null }
                                when {
                                    steps.length() == 0 -> JSONObject().put("ok", false).put("error", "Nothing to save: no steps")
                                    bad.isNotEmpty() -> JSONObject().put("ok", false).put("error", "Boldly can't do ${bad.joinToString()}")
                                    !engine.confirm(if (name != null && engine.routine(name) != null) "Replace “$title”?" else "Save “$title”?",
                                        listOf(engine.says(JSONObject().put("steps", steps)).ifEmpty { "${steps.length()} steps" }), req.optString("cause", "terminal"), "Save") ->
                                        JSONObject().put("ok", false).put("denied", true).put("error", "Not saved")
                                    else -> JSONObject().put("ok", true).put("name", engine.save(title, steps, name))
                                }
                            }
                            "delete" -> {
                                val n = req.optString("name")
                                when {
                                    engine.routine(n) == null -> JSONObject().put("ok", false).put("error", "There's no routine called $n")
                                    !engine.confirm("Remove “${engine.title(n)}”?", listOf("It goes from your list and from home."), req.optString("cause", "terminal"), "Remove") -> JSONObject().put("ok", false).put("denied", true).put("error", "Not removed")
                                    else -> JSONObject().put("ok", engine.remove(n))
                                }
                            }
                            "home" -> {
                                val n = req.optString("name")
                                when {
                                    engine.routine(n) == null -> JSONObject().put("ok", false).put("error", "There's no routine called $n")
                                    !engine.confirm("Put “${engine.title(n)}” on home?", emptyList(), req.optString("cause", "terminal"), "Put on home") -> JSONObject().put("ok", false).put("denied", true).put("error", "Not added")
                                    else -> { startActivity(Intent(this@EngineService, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("place", n)); JSONObject().put("ok", true) }
                                }
                            }
                            "allapps" -> {
                                val n = req.optString("name"); val on = req.optBoolean("on", true)
                                when {
                                    engine.routine(n) == null -> JSONObject().put("ok", false).put("error", "There's no routine called $n")
                                    !engine.confirm(if (on) "Show “${engine.title(n)}” in All apps?" else "Hide “${engine.title(n)}” from All apps?", emptyList(), req.optString("cause", "terminal"), if (on) "Show" else "Hide") -> JSONObject().put("ok", false).put("denied", true).put("error", "Not changed")
                                    else -> { startActivity(Intent(this@EngineService, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("allapps", n).putExtra("on", on)); JSONObject().put("ok", true) }
                                }
                            }
                            "apps" -> JSONObject().put("ok", true).put("apps", JSONArray(apps.list()))
                            "open" -> apps.dir(req.optString("app")).let { casa.cassidy.boldly.kit.AppView.open(this@EngineService, req.optString("app")); JSONObject().put("ok", true) }
                            "files" -> JSONObject().put("ok", true).put("files", apps.files(req.optString("app")))
                            "read" -> JSONObject().put("ok", true).put("text", apps.read(req.optString("app"), req.optString("path")))
                            "write" -> {
                                val a = req.optString("app"); val path = req.optString("path")
                                apps.dir(a)
                                if (!engine.confirm("Change $path in “$a”?", listOf("Boldly keeps the old one, so you can undo."), req.optString("cause", "terminal"), "Change")) JSONObject().put("ok", false).put("denied", true).put("error", "Not changed")
                                else { apps.write(a, path, req.optString("text"), req.optString("cause", "terminal")); JSONObject().put("ok", true) }
                            }
                            "undo" -> JSONObject().put("ok", true).put("path", apps.undo(req.optString("app"), req.optString("cause", "terminal")))
                            "restore" -> {
                                val a = req.optString("app"); apps.dir(a)
                                if (!engine.confirm("Put “$a” back as Boldly made it?", listOf("Your changes to it go."), req.optString("cause", "terminal"), "Put back")) JSONObject().put("ok", false).put("denied", true).put("error", "Not restored")
                                else { apps.restore(a, req.optString("cause", "terminal")); JSONObject().put("ok", true) }
                            }
                            "copy" -> {
                                val a = req.optString("app"); apps.dir(a)
                                val to = req.optString("to").ifEmpty { req.optString("title") }.ifEmpty { "$a copy" }
                                if (!engine.confirm("Make a copy of “$a”?", listOf("The copy is yours to change."), req.optString("cause", "terminal"), "Make a copy")) JSONObject().put("ok", false).put("denied", true).put("error", "Not copied")
                                else JSONObject().put("ok", true).put("name", apps.copy(a, to, req.optString("title").ifEmpty { null }, req.optString("cause", "terminal")))
                            }
                            // The whole Boldly folder, for `boldly files` and `boldly edit menu`.
                            // "menu", "home.json", "widgets/x" find the file in use (.cue, else .json).
                            "folder" -> JSONObject().put("ok", true).put("dir", folder.dir.path).put("files", folder.all())
                            "fread" -> {
                                val p = req.optString("path")
                                val f = if (p.startsWith("apps/") || p.startsWith("routines/") || p.contains('.') && !Folder.writable(p)) java.io.File(folder.dir, p) else folder.file(p)
                                if (!f.canonicalPath.startsWith(folder.dir.canonicalPath) || !f.isFile) JSONObject().put("ok", false).put("error", "Boldly has no file $p")
                                else {
                                    // Boldly's own files are CUE: a leftover .json is handed out as
                                    // its .cue, so the save goes where Boldly reads.
                                    val rel = f.relativeTo(folder.dir).path
                                    val own = rel.endsWith(".json") && (stem(rel) in STEMS || rel.startsWith("widgets/"))
                                    val t = f.readText()
                                    val cue = if (own) runCatching { Cue.write(Cue.parse(t), Cue.notes(t)) }.getOrNull() else null
                                    val path = if (cue != null) stem(rel) + ".cue" else rel
                                    JSONObject().put("ok", true).put("path", path).put("text", cue ?: t).put("writable", Folder.writable(path))
                                }
                            }
                            "fwrite" -> {
                                val p = req.optString("path").let { if (stem(it) in STEMS || it.startsWith("widgets/")) stem(it) + ".cue" else it }
                                when {
                                    !Folder.writable(p) -> JSONObject().put("ok", false).put("error", "Boldly writes $p itself, or doesn't use it")
                                    !engine.confirm("Change $p?", listOf("Boldly checks it first and keeps the old one, so you can undo."), req.optString("cause", "terminal"), "Change") -> JSONObject().put("ok", false).put("denied", true).put("error", "Not changed")
                                    else -> folder.applyAll(mapOf(p to req.optString("text")), "Changed $p in Terminal")[p].let { problem ->
                                        if (problem == null) JSONObject().put("ok", true).put("path", p) else JSONObject().put("ok", false).put("error", problem)
                                    }
                                }
                            }
                            "fundo" -> JSONObject().put("ok", folder.undo()).put("note", folder.undoNote ?: "")
                            // `boldly plugin on <name>`: the approval card for that plugin, on the phone.
                            "allow" -> {
                                val pkg = packageManager.getPackagesForUid(uid)?.firstOrNull().orEmpty()
                                engine.refreshOffers()
                                val o = engine.offers.byPlugin(pkg, req.optString("plugin"))
                                when {
                                    o == null -> JSONObject().put("ok", false).put("error", "Boldly doesn't see a plugin called ${req.optString("plugin")}")
                                    o.problem.isNotEmpty() -> JSONObject().put("ok", false).put("error", "${req.optString("plugin")} can't be used: ${o.problem}")
                                    req.has("hash") && req.optString("hash") != o.hash -> JSONObject().put("ok", false).put("error", "${req.optString("plugin")} changed since Boldly last read it. Try again.")
                                    engine.offers.on(o) -> JSONObject().put("ok", true).put("on", true)
                                    else -> {
                                        engine.record("allow ${o.key}", JSONObject().put("plugin", o.plugin).put("hash", o.hash), req.optString("cause", "terminal"), "asked")
                                        startActivity(android.content.Intent(this@EngineService, HomeActivity::class.java).putExtra("allow", o.key).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP))
                                        JSONObject().put("ok", true).put("asked", true).put("says", "Boldly is asking on the phone")
                                    }
                                }
                            }
                            "" -> JSONObject().put("ok", false).put("error", "The request had no op (hello, list, run or try)")
                            else -> JSONObject().put("ok", false).put("error", "Boldly doesn't know the op ${req.optString("op")} (it knows hello, list, run, try, get, save, delete, home, allapps, apps, open, files, read, write, undo, restore and copy)")
                        }
                    }.getOrElse { if (it is MadeApps.Bad) return@getOrElse JSONObject().put("ok", false).put("error", it.message); android.util.Log.w("BoldlyEngine", "${req.optString("op")} failed", it); JSONObject().put("ok", false).put("error", "Boldly hit a problem with ${req.optString("op")}: ${it.message ?: it}") }
                    answer(out)
                }
            }
        })
    }

    override fun onBind(intent: Intent): IBinder = messenger.binder

    override fun onDestroy() {
        thread.quitSafely()
        work.shutdown()
        super.onDestroy()
    }
}
