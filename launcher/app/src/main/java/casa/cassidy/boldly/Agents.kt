package casa.cassidy.boldly

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import org.json.JSONObject
import java.io.File

// The person's agent apps, from agents.json in the Boldly folder:
// {"default": id, "agents": [{id, name, app}]}. Every place Boldly offers
// help asks the default; holding it offers the others. Agents are plain
// apps: Boldly hands them text or files and they answer by sharing back.
class Agents(private val context: Context) {
    class Agent(val id: String, val name: String, val app: String)

    private val folder get() = Folder(context)
    private val file get() = folder.file("agents")
    private val prefs get() = context.getSharedPreferences("boldly-agents", Context.MODE_PRIVATE)

    private fun read(): JSONObject = runCatching { Cue.parse(file.readText()) }.getOrElse {
        runCatching { Cue.parse(context.assets.open("boldly/agents.cue").use { it.readBytes().decodeToString() }) }.getOrDefault(JSONObject())
    }

    // Names come from the installed app's own label when it's there, so a
    // renamed app never shows under its old name.
    fun all(): List<Agent> {
        val a = read().optJSONArray("agents") ?: return emptyList()
        val pm = context.packageManager
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("app").isNotEmpty() }
            .map { o ->
                val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(o.optString("app"), 0)).toString().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
                Agent(o.optString("id", o.optString("app")), label ?: o.optString("name", o.optString("app")), o.optString("app"))
            }
    }

    fun installed(a: Agent) = runCatching { context.packageManager.getPackageInfo(a.app, 0); true }.getOrDefault(false)

    fun here(): List<Agent> = all().filter(::installed)

    // The default if it's on the phone, else the first one that is.
    fun default(): Agent? {
        val id = read().optString("default")
        val here = here()
        return here.firstOrNull { it.id == id } ?: here.firstOrNull()
    }

    val name get() = default()?.name ?: "your agent"

    // Writes the choice into agents.json, keeping everything else in it.
    fun choose(id: String) {
        val o = read().put("default", id)
        folder.write("agents", o)
        prefs.edit().putBoolean("asked", true).apply()
    }

    // First run: asked once, unless replayed from Testing.
    var asked: Boolean
        get() = prefs.getBoolean("asked", false)
        set(v) { prefs.edit().putBoolean("asked", v).apply() }

    // Which of the agents on the phone take this kind of thing (text/plain,
    // image/jpeg, ...), default first.
    fun taking(mime: String): List<Agent> {
        val pm = context.packageManager
        val takers = pm.queryIntentActivities(Intent(Intent.ACTION_SEND).setType(mime), PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName }.toSet()
        val d = default()
        return here().filter { it.app in takers }.sortedBy { if (it.id == d?.id) 0 else 1 }
    }

    fun store(a: Agent) = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${a.app}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    // For status.json: who's here, the default, and what each takes.
    fun status(): JSONObject {
        val d = default()
        return JSONObject().put("default", d?.id ?: JSONObject.NULL).put("agents", org.json.JSONArray(all().map { a ->
            JSONObject().put("id", a.id).put("name", a.name).put("installed", installed(a))
                .put("takes", org.json.JSONArray(listOf("text/plain", "image/*", "application/pdf", "*/*").filter { m -> taking(m).any { it.id == a.id } }))
        }))
    }
}
