package casa.cassidy.boldly

import org.json.JSONObject

// Which menu.cue someone has: today's default, an older default nobody
// changed (replaced by today's on start), or one they made their own (kept,
// with "Try the new menu" in it).
object Menus {
    // The items of every default Boldly shipped before groups came.
    private val OLD = listOf(
        """[{"app":"@agent"},{"do":"open-file"},{"app":"@terminal"},{"do":"recent-files","max":2},{"do":"look"},{"do":"add-widget"},{"do":"undo"}]""",
    ).map { org.json.JSONArray(it).toString() }

    private fun items(m: JSONObject) = (m.optJSONArray("items") ?: org.json.JSONArray()).toString()

    fun untouched(m: JSONObject) = items(m) in OLD

    // No groups yet: a menu from before them.
    fun older(m: JSONObject) = (0 until (m.optJSONArray("items")?.length() ?: 0)).none { m.optJSONArray("items")?.optJSONObject(it)?.has("items") == true }
}
