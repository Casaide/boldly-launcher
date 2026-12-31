package casa.cassidy.boldly

import org.json.JSONObject

// Which menu.cue someone has: today's default, an older default nobody
// changed (replaced by today's on start), or one they made their own (kept,
// with "Try the new menu" in it).
object Menus {
    // The items of every default Boldly shipped before today's.
    private val OLD = listOf(
        """[{"app":"@agent"},{"do":"open-file"},{"app":"@terminal"},{"do":"recent-files","max":2},{"do":"look"},{"do":"add-widget"},{"do":"undo"}]""",
        // 0.9: the first groups, Codes first and Capabilities inside Your home.
        """[{"app":"@agent"},{"do":"open-file"},{"app":"@terminal"},{"label":"Codes","read":"code.list","path":"codes","each":{"label":"{name}","line":"{line}","mark":"{mark}","hue":"{colour}","run":"code.show","with":{"code":"{id}"}},"empty":{"label":"Scan a code","run":"code.scan"}},{"menu":"Add","icon":"plus","items":[{"do":"add-widget"},{"do":"add-folder"},{"do":"make"}]},{"menu":"Background and look","icon":"look","items":[{"do":"look"}]},{"menu":"Your home","icon":"home","items":[{"do":"your-files"},{"do":"capabilities"},{"do":"link"},{"do":"share-setup"},{"do":"edit-menu"}]},{"do":"undo"}]""",
        // 0.10: What Boldly can do at the top, before the Playground was.
        """[{"app":"@agent"},{"do":"open-file"},{"app":"@terminal"},{"do":"capabilities"},{"menu":"Add","icon":"plus","items":[{"do":"add-widget"},{"do":"add-folder"},{"do":"make"}]},{"menu":"Background and look","icon":"look","items":[{"do":"look"}]},{"label":"Codes","read":"code.list","path":"codes","each":{"label":"{name}","line":"{line}","mark":"{mark}","hue":"{colour}","run":"code.show","with":{"code":"{id}"}},"empty":{"label":"Scan a code","run":"code.scan"}},{"menu":"Your home","icon":"home","items":[{"do":"your-files"},{"do":"link"},{"do":"share-setup"},{"do":"edit-menu"}]},{"do":"undo"}]""",
    ).map { same(org.json.JSONArray(it)) }

    // The same text for the same items, whatever order the keys were read in.
    private fun same(v: Any?): String = when (v) {
        is JSONObject -> v.keys().asSequence().sorted().joinToString(",", "{", "}") { org.json.JSONObject.quote(it) + ":" + same(v.opt(it)) }
        is org.json.JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { same(v.opt(it)) }
        is String -> org.json.JSONObject.quote(v)
        else -> v.toString()
    }

    private fun items(m: JSONObject) = same(m.optJSONArray("items") ?: org.json.JSONArray())

    // Only the items count, and only while no app has extra rows.
    fun untouched(m: JSONObject) = items(m) in OLD && (m.optJSONObject("apps")?.length() ?: 0) == 0

    // No groups yet: a menu from before them.
    fun older(m: JSONObject) = (0 until (m.optJSONArray("items")?.length() ?: 0)).none { m.optJSONArray("items")?.optJSONObject(it)?.has("items") == true }
}
