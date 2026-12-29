package casa.cassidy.boldly

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject

// Files opened from Boldly's hold menu (Open a file), newest first, so the
// menu can offer them again. Only what was opened here; Android has no
// shared list of recent files. Each keeps its read grant across restarts.
class Recent(private val context: Context) {
    private val prefs = context.getSharedPreferences("recent", Context.MODE_PRIVATE)

    class File(val uri: Uri, val name: String, val type: String, val at: Long)

    fun list(): List<File> = runCatching { JSONArray(prefs.getString("files", "[]")) }.getOrDefault(JSONArray()).list().map {
        val o = it as JSONObject
        File(Uri.parse(o.getString("uri")), o.getString("name"), o.optString("type", "*/*"), o.getLong("at"))
    }

    // Keeps the grant and puts the file first.
    fun add(uri: Uri): File {
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "File"
        val type = context.contentResolver.getType(uri) ?: "*/*"
        val f = File(uri, name, type, System.currentTimeMillis())
        val keep = listOf(f) + list().filter { it.uri != uri }.take(9)
        prefs.edit().putString("files", JSONArray(keep.map { JSONObject().put("uri", it.uri.toString()).put("name", it.name).put("type", it.type).put("at", it.at) }).toString()).apply()
        return f
    }

    fun view(f: File) = Intent(Intent.ACTION_VIEW).setDataAndType(f.uri, f.type)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    // The app that opens this kind of file, when there's one choice.
    fun app(f: File): String? = context.packageManager.resolveActivity(view(f), 0)?.activityInfo?.packageName?.takeIf { it != "android" }

    // A Boldly file: applied through review rather than opened elsewhere.
    fun ours(f: File) = f.name.startsWith("boldly-setup") || Regex("^(home|dock|theme|menu)(\\s*\\(\\d+\\)|-\\d+)?\\.json$", RegexOption.IGNORE_CASE).matches(f.name)
}
