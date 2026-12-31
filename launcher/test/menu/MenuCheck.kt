package casa.cassidy.boldly

import java.io.File

// An untouched older default is replaced; today's default, or one with
// extra rows for an app, is kept.
fun main(args: Array<String>) {
    val old = Cue.parse(File(args[0]).readText())
    val now = Cue.parse(File(args[1]).readText())
    var bad = 0
    fun check(what: String, ok: Boolean) { if (!ok) { bad++; println("FAIL $what") } }
    check("0.9 default is untouched", Menus.untouched(old))
    check("0.9 default with dev off is untouched", Menus.untouched(Cue.parse(File(args[0]).readText().replace("dev: true", "dev: false"))))
    check("today's default is kept", !Menus.untouched(now))
    check("extra app rows are kept", !Menus.untouched(old.put("apps", org.json.JSONObject().put("x", org.json.JSONArray()))))
    check("today's default has groups", !Menus.older(now))
    println(if (bad == 0) "menu: all passed" else "menu: $bad failed")
    if (bad > 0) kotlin.system.exitProcess(1)
}
