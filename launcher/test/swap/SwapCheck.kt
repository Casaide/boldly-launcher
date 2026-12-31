package casa.cassidy.boldly
fun main() {
    var bad = 0
    fun check(what: String, input: String, want: Set<String>) {
        val r = Swap.take("", input.toByteArray())
        val ok = r.files.keys == want
        if (what.startsWith("pasted")) println("   reason: " + r.skipped)
        println((if (ok) "ok   " else "FAIL ") + what + "  -> " + r.files.keys + " " + r.skipped); if (!ok) bad++
    }
    check("named block in prose", "Here you go:\n\n<!-- boldly:file routines/torch-switch.cue -->\n```json\n{\"title\": \"Torch switch\", \"steps\": []}\n```\nEnjoy", setOf("routines/torch-switch.cue"))
    check("unnamed block, routine by content", "Sure!\n```json\n{\"title\": \"Torch switch\", \"steps\": [{\"call\": \"torch.toggle\"}]}\n```", setOf("routines/torch-switch.cue"))
    check("app snippet without title or screen: says what's missing", "```json\n{\n  // light\n  \"live\": {}, \"values\": {}, \"rules\": [],\n}\n```", emptySet())
    check("pasted app without braces", java.io.File("" + (System.getenv("HERE") ?: ".") + "/paste.txt").readText(), emptySet())
    check("my-torch.md", "<!-- boldly:file apps/my-torch/app.json -->\n```json\n{\"title\": \"My torch\", \"screens\": {}}\n```", setOf("apps/my-torch/app.json"))
    check("bare app.json with title", "{\"title\": \"Radar\", \"screens\": {}}", setOf("apps/radar/app.cue"))
    check("smart quotes + trailing comma", "{\u201Ctitle\u201D: \u201CQuiet\u201D, \u201Csteps\u201D: [],}", setOf("routines/quiet.cue"))
    check("path written in bold before block", "**apps/radar/app.json**\n```json\n{\"title\": \"Radar\"}\n```\n**apps/radar/screens/main.json**\n```json\n{}\n```", setOf("apps/radar/app.json", "apps/radar/screens/main.json"))
    check("a plugin, its cue and script", "Here's your plugin:\n\n<!-- boldly:file plugins/news/plugin.cue -->\n```cue\nname: \"news\"\nsite: \"https://example.org\"\nscript: \"news.js\"\nreads: top: title: \"Top\"\n```\n\n<!-- boldly:file plugins/news/news.js -->\n```js\nboldly.read('top', () => ({items: []}))\n```", setOf("plugins/news/plugin.cue", "plugins/news/news.js"))
    check("home by keys", "{\"items\": [\"@agent\"], \"clock\": true}", setOf("home"))
    check("not json", "hello there", emptySet())
    if (bad > 0) { println("$bad failed"); kotlin.system.exitProcess(1) }
}
