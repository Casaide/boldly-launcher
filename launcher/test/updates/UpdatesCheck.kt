package casa.cassidy.boldly

import org.json.JSONArray

// UpdateRules: which release is newest, what its card says, and when it's put away.
fun main() {
    var bad = 0
    fun check(what: String, ok: Boolean) { if (!ok) { bad++; println("FAIL $what") } }

    check("a release build", UpdateRules.release("0.22.1") == "0.22.1")
    check("not a release build", UpdateRules.release("0.1-abc1234") == null && UpdateRules.release("demos") == null && UpdateRules.release(null) == null)

    check("Play", UpdateRules.source("com.android.vending") == "play")
    check("a store with Play's copy", UpdateRules.source("com.aurora.store") == "store")
    check("Obtainium", UpdateRules.source("dev.imranr.obtainium.fdroid") == "obtainium")
    check("anything else is GitHub", UpdateRules.source(null) == "github" && UpdateRules.source("com.android.shell") == "github")

    check("newer", UpdateRules.newer("0.23.0", "0.22.9") && UpdateRules.newer("1.0.0", "0.99.99") && UpdateRules.newer("0.22.10", "0.22.9"))
    check("not newer", !UpdateRules.newer("0.22.1", "0.22.1") && !UpdateRules.newer("0.9.0", "0.22.0"))

    val list = JSONArray("""[
      {"tag_name": "terminal-0.9.0", "draft": false, "prerelease": false, "body": "", "published_at": "2027-01-01T12:00:00Z"},
      {"tag_name": "boldly-0.24.0", "draft": true, "prerelease": false, "body": "", "published_at": "2027-01-01T12:00:00Z"},
      {"tag_name": "boldly-0.23.0", "draft": false, "prerelease": false, "published_at": "2027-01-01T12:00:00Z",
       "body": "### New\n\n- **Updates from home.** A card says when a new Boldly is out.\n- **Faster start.** It opens sooner.\n\n### Fixed\n\n- **Sharper lines.** No more dots."},
      {"tag_name": "boldly-0.22.1", "draft": false, "prerelease": false, "body": "", "published_at": "2026-12-31T12:00:00Z"}
    ]""")
    val r = UpdateRules.newest(list)
    check("newest Boldly, no drafts, no Terminal", r?.version == "0.23.0")
    check("notes are the bold leads", r?.notes == "Updates from home, Faster start, Sharper lines")
    check("published time", r?.at == java.time.Instant.parse("2027-01-01T12:00:00Z").toEpochMilli())
    check("many leads", UpdateRules.notes("- **A.** x\n- **B** y\n- **C.** z\n- **D.** w") == "A, B, C and more")
    check("no leads", UpdateRules.notes("Just words") == "")

    val now = r!!.at + 60_000
    check("out for GitHub", UpdateRules.out("0.22.1", r, "github", now)?.version == "0.23.0")
    check("nothing when up to date", UpdateRules.out("0.23.0", r, "github", now) == null)
    check("a store waits a day", UpdateRules.out("0.22.1", r, "store", now) == null && UpdateRules.out("0.22.1", r, "store", r.at + UpdateRules.DAY + 1) != null)
    check("nothing known", UpdateRules.out("0.22.1", null, "github", now) == null)

    check("Play: none", UpdateRules.out(PlayState("none", 0, 0)) == null)
    check("Play: available is out", UpdateRules.out(PlayState("available", 5, 0))?.kind == "out")
    check("Play: downloading", UpdateRules.out(PlayState("downloading", 5, 42)).let { it?.kind == "downloading" && it.percent == 42 })

    val out = Out("out", "0.23.0", "", 0)
    check("not put away", !UpdateRules.away(out, "out:0.23.0", null, 0, now))
    check("that one stays away", UpdateRules.away(out, "out:0.23.0", "out:0.23.0", 0, now + 10 * UpdateRules.DAY))
    check("another is quiet for a day", UpdateRules.away(Out("out", "0.24.0", "", 0), "out:0.24.0", "out:0.23.0", now, now + 1000))
    check("then said", !UpdateRules.away(Out("out", "0.24.0", "", 0), "out:0.24.0", "out:0.23.0", now, now + UpdateRules.DAY + 1))
    check("ready is new", !UpdateRules.away(Out("ready", "", "", 0), "ready:5", "out:5", now, now + 1000))

    println(if (bad == 0) "updates: all good" else "updates: $bad failed")
    if (bad > 0) kotlin.system.exitProcess(1)
}
