package casa.cassidy.boldly

import android.content.Context
import casa.cassidy.boldly.kit.AppView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Apps made from files (apps/<name>/ in the Boldly folder):
// listing, reading, changing and copying them, for All apps and for
// Terminal over the engine link. Paths never leave apps/<name>/. Examples
// can be changed too (Boldly's updates skip edited files; restore puts the
// original back). Each change keeps the file as it was, so Undo works.
class MadeApps(private val context: Context) {
    private val root get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "boldly/apps")
    private val kept get() = File(context.filesDir, "app-undo")
    private val examples get() = context.assets.list("boldly/apps").orEmpty().toSet()

    class Bad(message: String) : Exception(message)

    fun list(): List<JSONObject> = AppView.list(context)

    fun has(app: String) = list().any { it.optString("name") == app }

    fun example(app: String) = app in examples

    fun dir(app: String): File {
        if (!Regex("[a-z0-9][a-z0-9-]{0,40}").matches(app) || !has(app)) throw Bad("There's no app called $app")
        return AppView.dir(context, app)
    }

    // Every file in it, with sizes.
    fun files(app: String): JSONArray {
        val d = dir(app)
        return JSONArray(d.walkTopDown().filter { it.isFile }.sortedBy { it.path }.map { f ->
            JSONObject().put("path", f.relativeTo(d).path).put("size", f.length()).put("at", f.lastModified())
        }.toList())
    }

    private fun file(app: String, path: String): File {
        val d = dir(app).canonicalFile
        val f = File(d, path).canonicalFile
        if (path.isEmpty() || !f.path.startsWith(d.path + File.separator)) throw Bad("$path is outside $app")
        return f
    }

    fun read(app: String, path: String): String {
        val f = file(app, path)
        if (!f.isFile) throw Bad("$app has no $path")
        if (f.length() > 1_000_000) throw Bad("$path is too big to read here")
        return f.readText()
    }

    // Checks first: a .json file must still read as JSON, a .cue one as CUE.
    fun write(app: String, path: String, text: String, cause: String) {
        val f = file(app, path)
        if (path.endsWith(".cue")) runCatching { Cue.loose(text) }.onFailure { throw Bad("$path isn't CUE Boldly can read: ${it.message}") }
        if (path.endsWith(".json")) runCatching { JSONObject(text.lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")) }.onFailure { throw Bad("$path isn't valid JSON: ${it.message}") }
        if (text.length > 1_000_000) throw Bad("That's too big for one file")
        val k = File(File(kept, app), path)
        k.parentFile?.mkdirs()
        if (f.exists()) f.copyTo(k, overwrite = true) else { k.delete(); File(k.path + ".new").writeText("") }
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, ".${f.name}.tmp")
        tmp.writeText(text); tmp.renameTo(f)
        File(File(kept, app), "last").writeText(path)
        log("app.write", JSONObject().put("app", app).put("path", path), cause)
    }

    // Puts back the file the last change replaced.
    fun undo(app: String, cause: String): String {
        val last = File(File(kept, app), "last")
        if (!last.exists()) throw Bad("Nothing to undo in $app")
        val path = last.readText()
        val k = File(File(kept, app), path)
        val f = file(app, path)
        when {
            k.exists() -> k.copyTo(f, overwrite = true)
            File(k.path + ".new").exists() -> { f.delete(); File(k.path + ".new").delete() }
        }
        last.delete()
        log("app.undo", JSONObject().put("app", app).put("path", path), cause)
        return path
    }

    fun restore(app: String, cause: String) {
        if (!example(app)) throw Bad("$app isn't one of Boldly's examples")
        AppView.restore(context, app)
        log("app.restore", JSONObject().put("app", app), cause)
    }

    // A copy under a new name that is free to change; the title too if given.
    fun copy(app: String, to: String, title: String?, cause: String): String {
        val from = dir(app)
        val base = to.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "$app-copy" }.take(40)
        var name = base; var n = 2
        while (File(root, name).exists() || name in examples) name = "$base-${n++}"
        val d = File(root, name)
        from.copyRecursively(d)
        AppView.part(d, "app")?.let { spec -> runCatching { AppView.retitle(spec) { title ?: "$it (mine)" } } }
        log("app.copy", JSONObject().put("app", app).put("to", name), cause)
        return name
    }

    // Deleting moves the folder aside (outside the Boldly folder, on the same
    // storage) so Undo can bring it back; one kept per app name. An example
    // stays gone after updates too.
    private val trash get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "app-trash")

    fun delete(app: String, cause: String) {
        val d = dir(app)
        val to = File(trash, app)
        to.deleteRecursively(); trash.mkdirs()
        if (!d.renameTo(to)) { d.copyRecursively(to, overwrite = true); d.deleteRecursively() }
        if (example(app)) AppView.setRemoved(context, app, true)
        log("app.delete", JSONObject().put("app", app), cause)
    }

    fun undelete(app: String, cause: String) {
        val from = File(trash, app)
        if (!from.isDirectory) throw Bad("$app can't be brought back")
        val d = File(root, app)
        if (d.exists()) throw Bad("There's already an app called $app")
        if (!from.renameTo(d)) { from.copyRecursively(d); from.deleteRecursively() }
        AppView.setRemoved(context, app, false)
        log("app.undelete", JSONObject().put("app", app), cause)
    }

    private fun log(action: String, with: JSONObject, cause: String) = Engine.of(context).record(action, with, cause, "done")
}
