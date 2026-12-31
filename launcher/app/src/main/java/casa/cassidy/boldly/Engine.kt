package casa.cassidy.boldly

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// Boldly's capabilities, the way its Go engine (Casaide/boldly) would serve
// them: list what can be done, try it (reads run, acts are held back), run
// it, save a row of steps as a routine. Verbs come from the phone (Phone);
// routines are Subroutine files in <folder>/routines/<name>.cue, the same
// files the engine reads. The engine can take this place later with the
// same names and files.
//
// Who may run what is the host's part: reads run once the person has
// allowed them, acts ask each time unless they said always, and risky acts
// (send, pay, delete, install) always ask. Every run is logged with what
// caused it. Any thread but the main one (asking waits for the person).
class Engine private constructor(private val context: Context) {
    val store = AppStore(context).apply { start() }
    private val phone by lazy { Phone(context, store) }
    private val prefs = context.getSharedPreferences("boldly-allow", Context.MODE_PRIVATE)
    private val routinesDir get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "boldly/routines")
    private val log get() = File(context.filesDir, "actions.log")

    // One list: the phone's own, then the kit's (those only where the names are
    // new), then maps (handed to the map app until Boldly draws its own),
    // then films and series from Jellyfin, then saved codes.
    // Each with the pack it belongs to (Packs.kt), or none for ones that are always on.
    private val builtIn: List<Pair<String?, Verb>> by lazy {
        val kit = casa.cassidy.boldly.kit.Kit.verbs(context)
        (phone.verbs + kit.filter { h -> phone.verbs.none { it.name == h.name } }).map { null to it } +
            Maps(context).verbs(locate = { Maps.here(kit) }).map { "maps" to it } + Jellyfin.of(context).verbs.map { "videos" to it } +
            casa.cassidy.boldly.codes.Codes.of(context).verbs.map { "codes" to it } + Remember.verbs(context).map { null to it } + demoVerbs().map { null to it }
    }
    // DEMO BRANCH ONLY: made-up readings for the emulator pictures.
    private fun demoVerbs(): List<Verb> {
        val now = System.currentTimeMillis()
        val names = listOf("Maria", "Teo", "Ana", "Ben", "Kiril", "Mira", "Lena", "Ivo", "Sofi", "Dani", "Petar", "Nia", "Raya", "Boris", "Elka", "Toma", "Vera", "Gosho", "Zara", "Emil", "Yana", "Kalin", "Desi", "Momo", "Rumi", "Stefi", "Vlad", "Iva", "Ognyan", "Lora")
        fun people(n: Int) = JSONObject().put("people", JSONArray().apply {
            for (i in 0 until n) {
                val here = i % 7 == 0
                val hops: Any = when { here -> 0; i % 5 == 4 -> JSONObject.NULL; else -> 1 + i % 4 }
                val ways = when { here -> JSONArray().put("bluetooth"); hops == JSONObject.NULL -> JSONArray().put(if (i % 2 == 0) "irc" else "bitchat"); i % 6 == 1 -> JSONArray().put("lora").put("irc"); else -> JSONArray().put("lora") }
                put(JSONObject().put("id", "p$i").put("name", names[i % names.size]).put("saved", i % 3 == 0).put("ways", ways).put("here", here).put("heard", now - i * 60_000L).put("hops", if (here) JSONObject.NULL else hops))
            }
        })
        return listOf(
            Verb("people.many", "Who's around", "read", "radio", "People and radios around (made up for the emulator)") { people(30) },
            Verb("people.few", "Who's around (few)", "read", "radio", "made up") { people(6) },
            Verb("people.one", "Who's around (one)", "read", "radio", "made up") { JSONObject().put("people", JSONArray().put(JSONObject().put("id", "p1").put("name", "Maria").put("saved", true).put("ways", JSONArray().put("bluetooth")).put("here", true).put("heard", now).put("hops", JSONObject.NULL))) },
            Verb("people.none", "Who's around (nobody)", "read", "radio", "made up") { JSONObject().put("people", JSONArray()) },
            Verb("bluetooth.near", "Bluetooth nearby", "read", "bluetooth", "made up") {
                JSONObject().put("devices", JSONArray().apply {
                    listOf("Headphones" to -48, "Car" to -71, "Watch" to -55, "Speaker" to -63, "TV" to -80, "Laptop" to -59).forEachIndexed { i, (n, r) -> put(JSONObject().put("name", n).put("address", "AA:BB:CC:00:00:0$i").put("rssi", r)) }
                })
            },
            Verb("power.history", "Power today", "read", "battery", "made up") {
                JSONObject().put("readings", JSONArray().apply {
                    listOf(320, 280, 300, 900, 1500, 700, 450, 400, 1200, 2100, 800, 500).forEachIndexed { i, w -> put(JSONObject().put("time", java.time.Instant.ofEpochMilli(now - (11 - i) * 1800_000L).toString()).put("watts", w)) }
                })
            },
        )
    }
    val packs = Packs(context)
    private val own: List<Verb> get() = builtIn.filter { (p, _) -> p == null || packs.on(p) }.map { it.second }
    // A pack's verbs, on or off, for searching What Boldly can do.
    fun packVerbs(id: String) = builtIn.filter { it.first == id }.map { it.second }

    // Turns a pack on or off, logged like any other change.
    fun setPack(id: String, on: Boolean, cause: String) {
        packs.set(id, on)
        record("pack.${if (on) "on" else "off"}", JSONObject().put("pack", id), cause, "done")
    }
    // Other apps' capabilities, once the person turned each app on.
    val offers = Offers(context).apply { runCatching { find() } }
    @Volatile private var theirs: List<Verb> = emptyList()
    init { offers.onChange = { Thread { refreshOffers() }.start() } }

    fun refreshOffers() { runCatching { offers.find() }; theirs = runCatching { offers.verbs() }.getOrDefault(emptyList()) }
    init { refreshOffers() }
    val verbs: List<Verb> get() = if (theirs.isEmpty()) own else own + theirs
    fun verb(name: String) = verbs.firstOrNull { it.name == name }

    // What Subroutine's syntax needs to know of each verb (Syntax.kt).
    val syntax = Syntax.Catalog { n ->
        verb(n)?.let { v ->
            val own = OWN.any { n.startsWith(it) } || n == "time.now" || n == "time.wait"
            val items = if (n in LISTS) "items" else ""
            Syntax.Verb(v.tier, items, own && items.isEmpty(), v.params.map { (k, t) ->
                Syntax.Param(k.removeSuffix("?"), k.endsWith("?"), when { t.startsWith("[") -> "a list"; t.startsWith("{") -> "a map"; else -> "" })
            })
        }
    }

    // Whether a routine's thing is on now (the torch), for its home tile; null if it has no such state.
    fun lit(r: JSONObject): Boolean? = if (calls(r, HashSet()).any { it.startsWith("torch.") }) phone.torchOn else null
    fun onTorch(f: () -> Unit) { phone.torchListeners += f }

    // What each capability is for, with its colour: the one grouping the
    // sheet, Put together, Terminal and capabilities.json all use.
    class Group(val id: String, val title: String, val colour: String, val entities: Set<String>)
    val groups = listOf(
        Group("yours", "Yours", "#7B5CE6", emptySet()),
        Group("light", "Light and screen", "#E0A100", setOf("torch", "screen")),
        Group("sound", "Sound, speech and video", "#E0603A", setOf("volume", "sound", "speech", "media", "video")),
        Group("radio", "Radios and location", "#1F8FC4", setOf("wifi", "bluetooth", "nfc", "location", "net", "radio", "lora", "irc", "place", "maps")),
        Group("sensors", "Sensors and battery", "#1E9F6F", setOf("sensors", "battery")),
        Group("apps", "Apps, people and notices", "#3D6BE0", setOf("app", "notification", "phone", "person", "notice", "catchup", "code", "memory")),
        Group("time", "Time and plans", "#C2408E", setOf("timer", "alarm", "time", "event", "calendar")),
        Group("logic", "Lists, numbers and words", "#6A7590", setOf("list", "num", "rand", "text", "map")),
    )
    // The groups, then one per app the person turned on.
    fun allGroups(): List<Group> = groups.dropLast(1) + offers.found.filter(offers::on).map { Group("app:${it.name}", it.label, "#0E9AA7", setOf(it.name)) } + groups.last()

    fun groupOf(entity: String) = groups.firstOrNull { entity in it.entities }
        ?: offers.offerOf(entity)?.let { Group("app:${it.name}", it.label, "#0E9AA7", setOf(it.name)) } ?: groups.last()

    // Every action: phone verbs, then saved routines.
    fun list(): JSONArray {
        val out = JSONArray()
        runCatching { Starts.sync(context) }
        verbs.forEach { v -> val g = groupOf(v.entity); out.put(v.json("phone").put("group", g.id).put("groupTitle", g.title).put("colour", g.colour)) }
        routines().forEach { (name, r) ->
            out.put(JSONObject().put("name", name).put("title", r.optString("title", name)).put("kind", "routine")
                .put("tier", if (acts(r, HashSet())) "act" else "read").put("glyph", glyphOf(r)).put("source", "routines")
                .put("summary", line(name, r)).put("params", r.optJSONObject("params") ?: JSONObject())
                .put("group", "yours").put("groupTitle", "Yours").put("colour", groups[0].colour))
        }
        return out
    }

    fun routines(): List<Pair<String, JSONObject>> = routinesDir.listFiles { f -> f.name.endsWith(".cue") }.orEmpty().sortedBy { it.name }.mapNotNull { f ->
        runCatching { Cue.loose(f.readText()) }.getOrNull()?.let { f.name.removeSuffix(".cue") to it }
    }

    // A file Boldly can't read is left out, never a crash; why goes in problems.
    fun routine(name: String) = File(routinesDir, "$name.cue").takeIf { it.exists() }?.let { f ->
        runCatching { Cue.loose(f.readText()) }.onFailure { problems[name] = "routines/$name.cue can't be read: ${it.message}" }.getOrNull()
    }
    val problems = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun title(name: String) = verb(name)?.title ?: routine(name)?.optString("title") ?: name

    // A routine in a few words: "Torch, then Timer".
    fun says(r: JSONObject): String = (r.optJSONArray("steps") ?: JSONArray()).list().filterIsInstance<JSONObject>().mapNotNull { s ->
        s.optString("title").ifEmpty { null } ?: s.optString("call").ifEmpty { s.optString("run") }.ifEmpty { null }?.let(::title)
    }.joinToString(", then ")

    // A routine that is one reading on its own (what Put on home made of a
    // reading): the verb and what it's given, so it can be shown as an
    // answer, or a widget, rather than run and "Done".
    fun lone(name: String): Pair<String, JSONObject>? {
        val r = routine(name) ?: return null
        if (r.has("start")) return null
        val steps = r.optJSONArray("steps") ?: return null
        val s = steps.optJSONObject(0)?.takeIf { steps.length() == 1 } ?: return null
        val v = verb(s.optString("call")) ?: return null
        if (!v.reads || s.keys().asSequence().any { it !in setOf("call", "with", "title", "as") }) return null
        return v.name to (s.optJSONObject("with") ?: JSONObject())
    }

    fun glyphOf(r: JSONObject) = calls(r, HashSet()).firstNotNullOfOrNull { verb(it)?.glyph } ?: "routine"

    // Ready-made routines shipped in assets/boldly/examples, only those whose
    // verbs this phone has.
    fun examples(): List<JSONObject> = runCatching { context.assets.list("boldly/examples") }.getOrNull().orEmpty().sorted()
        .filter { it.endsWith(".cue") }
        .mapNotNull { f -> runCatching { Cue.loose(context.assets.open("boldly/examples/$f").bufferedReader().readText()) }.getOrNull() }
        .filter { r -> calls(r, HashSet()).all { verb(it) != null } }

    private fun acts(r: JSONObject, seen: MutableSet<String>): Boolean = calls(r, seen).any { verb(it)?.reads == false }

    // The verbs a routine can call, through the routines it runs.
    private fun calls(r: JSONObject, seen: MutableSet<String>): List<String> {
        val out = ArrayList<String>()
        fun walk(steps: JSONArray?) {
            steps?.list()?.filterIsInstance<JSONObject>()?.forEach { s ->
                s.optString("call").takeIf { it.isNotEmpty() }?.let(out::add)
                s.optString("run").takeIf { it.isNotEmpty() && seen.add(it) }?.let { n -> routine(n)?.let { out += calls(it, seen) } }
                listOf("then", "else", "do", "repeat", "try", "catch").forEach { walk(s.optJSONArray(it)) }
            }
        }
        walk(r.optJSONArray("steps"))
        return out
    }

    // Saves steps as a routine named from the title; returns its name.
    // start: how it starts by itself ({every}, {at, days} or {when}), kept as
    // given; null for one you start yourself.
    fun save(title: String, steps: JSONArray, over: String? = null, start: JSONObject? = null): String {
        val base = title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "mine" }.let { if (it[0].isLetter()) it else "r-$it" }.take(28)
        var name = over ?: base
        var n = 2
        if (over == null) while (File(routinesDir, "$name.cue").exists()) name = "$base-${n++}"
        routinesDir.mkdirs()
        val tmp = File(routinesDir, ".$name.tmp")
        tmp.writeText("// Made on the phone with Boldly's Put together.\n" + Cue.write(JSONObject().put("name", name).put("title", title).apply { if (start != null && start.length() > 0) put("start", start) }.put("params", JSONObject()).put("steps", steps)))
        tmp.renameTo(File(routinesDir, "$name.cue"))
        runCatching { Starts.sync(context) }
        return name
    }

    // ---- Running -------------------------------------------------------

    class Result(val ok: Boolean, val value: Any? = null, val error: String? = null, val denied: Boolean = false, val held: JSONArray? = null, val needs: String? = null) {
        fun json() = JSONObject().put("ok", ok).apply {
            if (value != null) put("result", value)
            if (error != null) put("error", error)
            if (denied) put("denied", true)
            if (held != null) put("held", held)
        }
    }

    // Runs a verb or routine after asking where it must. cause: what pressed
    // it ("menu", "home", "widget", "terminal").
    fun run(name: String, params: JSONObject, cause: String): Result {
        val verb = verb(name)
        val r = if (verb == null) routine(name) ?: return Result(false, error = "Boldly has no action called $name") else null
        val need = (if (verb != null) listOf(verb) else calls(r!!, HashSet()).distinct().mapNotNull(::verb)).filter { !allowed(it) && (it.risky || it.name !in permitted) }
        // Started by the clock (start: every), nobody is there to ask: only what's already allowed runs.
        if (need.isNotEmpty() && (cause in QUIET || !ask(name, need, params, cause))) { record(name, params, cause, "not allowed"); return Result(false, error = "Not allowed", denied = true) }
        used(name)
        return try {
            val v = if (verb != null) verb.run(params) else Runner(false).routine(r!!, params)
            record(name, params, cause, "done")
            Result(true, v)
        } catch (e: Problem) {
            record(name, params, cause, e.message ?: "failed"); Result(false, error = e.message)
        } catch (e: SecurityException) {
            record(name, params, cause, e.toString())
            val needs = Regex("android\\.permission\\.[A-Z_]+").find(e.message ?: "")?.value
            Result(false, error = "Boldly needs your OK on Android for this first.", needs = needs)
        } catch (e: Exception) {
            record(name, params, cause, e.toString()); Result(false, error = e.message?.takeIf { !it.contains("android.permission") } ?: "That didn't work on this phone.")
        }
    }

    // Causes with nobody there to ask (the clock, catch-up reading in the
    // background): only what's already allowed runs.
    private val QUIET = setOf("every", "catch-up", "reading")
    fun allowedNow(name: String) = verb(name)?.let { allowed(it) || it.name in permitted } ?: false

    // Reads run for real, acts are held back and listed. Nothing is asked
    // for acts; reads still need the person's OK once.
    fun tryIt(name: String, params: JSONObject, cause: String): Result {
        val verb = verb(name)
        val runner = Runner(true)
        return try {
            val v = if (verb != null) runner.call(verb, params) else runner.routine(routine(name) ?: return Result(false, error = "Boldly has no action called $name"), params)
            Result(true, v, held = runner.held)
        } catch (e: Exception) { Result(false, error = e.message, held = runner.held) }
    }

    // Put together's Try: steps not saved yet. seen hears each step as it
    // goes: "did" with a read's real answer, "held" for an act not done,
    // "yes"/"no" for which way an if went.
    // args: what it is given, such as a pretend event's reading.
    fun trySteps(steps: JSONArray, args: JSONObject = JSONObject(), seen: ((JSONObject, String, Any?) -> Unit)? = null): Result {
        val runner = Runner(true).also { it.seen = seen }
        return try { Result(true, runner.routine(JSONObject().put("steps", steps), args), held = runner.held) }
        catch (e: Exception) { Result(false, error = e.message, held = runner.held) }
    }

    private fun allowed(v: Verb) = !v.risky && when (prefs.getString(v.name, null)) {
        "always" -> true
        "ok" -> v.reads
        else -> false
    }

    fun record(name: String, params: JSONObject, cause: String, outcome: String) = runCatching {
        log.appendText(JSONObject().put("at", System.currentTimeMillis()).put("action", name).put("with", params).put("cause", cause).put("outcome", outcome).toString() + "\n")
        if (log.length() > 512 * 1024) log.writeText(log.readLines().takeLast(500).joinToString("\n", postfix = "\n"))
    }

    // What a routine remembers between runs ("for", "once"): Boldly's own
    // for its routines, or one an app keeps for its own (AppActivity).
    interface Memory {
        fun get(k: String): String?
        fun put(k: String, v: String?)
    }

    private val ownMemory = object : Memory {
        val p = context.getSharedPreferences("boldly-once", Context.MODE_PRIVATE)
        // Older builds kept counts as ints.
        override fun get(k: String): String? = p.all[k]?.toString()
        override fun put(k: String, v: String?) { if (v == null) p.edit().remove(k).apply() else p.edit().putString(k, v).apply() }
    }

    // did: what it really did, in words ("Torch on"), for the card on home.
    class Ran(val ok: Boolean, val value: Any? = null, val error: String? = null, val due: Long? = null, val did: List<String> = emptyList(), val denied: Boolean = false)

    // Boldly's own memory for its routines, for those that start by themselves.
    val memory: Memory get() = ownMemory

    // What a routine acts with that isn't allowed to run without asking yet.
    fun needs(r: JSONObject): List<Verb> = calls(r, HashSet()).distinct().mapNotNull(::verb).filter { !allowed(it) }

    // Turning on one that starts by itself: what it acts with runs from now
    // on without asking. Risky ones (reaching other people) never do: they
    // still ask each time, so a run that needs one stops and says so.
    fun allowAlways(r: JSONObject) = needs(r).filter { !it.risky }.forEach { prefs.edit().putString(it.name, "always").apply() }

    // Runs a routine read already (an app's routines/<n>.cue) with its args,
    // its own memory and the time now. due: when to run it again even if
    // nothing new comes, because a "for 2s" is waiting; null when none is.
    // A routine that starts on an event needs its reading in args (under
    // its "as", else "event"). Asks for what isn't allowed yet, unless
    // nobody is there (cause "every").
    fun runWith(r: JSONObject, args: JSONObject, memory: Memory, cause: String, now: Long = System.currentTimeMillis()): Ran {
        r.optJSONObject("start")?.optJSONObject("when")?.let { w ->
            val n = w.optString("as").ifEmpty { "event" }
            if (!args.has(n)) return Ran(false, error = "${r.optString("title", "This")} runs on ${w.optString("event")}, and no reading came with it")
        }
        val need = calls(r, HashSet()).distinct().mapNotNull(::verb).filter { !allowed(it) && (it.risky || it.name !in permitted) }
        // Started by the clock or an event (cause "every", "start:…"): nobody is there to ask.
        val nobody = cause == "every" || cause.startsWith("start:")
        if (need.isNotEmpty() && (nobody || !ask(r.optString("name"), need, args, cause))) return Ran(false, error = "Not allowed", denied = true)
        val runner = Runner(false, memory, now)
        return try { Ran(true, runner.routine(r, args), due = runner.due, did = runner.did) }
        catch (e: Exception) { Ran(false, error = e.message, due = runner.due, did = runner.did) }
    }

    private inner class Runner(val trying: Boolean, val memory: Memory = ownMemory, val now: Long = System.currentTimeMillis()) {
        // The soonest a waiting "for <time>" comes due.
        var due: Long? = null
        val held = JSONArray()
        var budget = 2000
        var seen: ((JSONObject, String, Any?) -> Unit)? = null
        private var wasHeld = false

        fun call(v: Verb, with: JSONObject): Any? {
            if (--budget < 0) throw Problem("This routine ran too many steps")
            // Waiting is held in Try too, so trying a routine never sits still.
            wasHeld = (!v.reads || v.name == "time.wait") && trying
            if (wasHeld) {
                held.put(JSONObject().put("verb", v.name).put("title", v.would(with)).put("params", with))
                return null
            }
            if (trying && !allowed(v) && !ask(v.name, listOf(v), with, "try")) throw Problem("Not allowed")
            return v.run(with).also { if (!v.reads) did += v.would(with) }
        }
        val did = ArrayList<String>()

        val names = ArrayList<String>()
        fun routine(r: JSONObject, args: JSONObject): Any? {
            names.add(r.optString("name"))
            try { return body(r, args) } finally { names.removeAt(names.size - 1) }
        }

        private fun body(r: JSONObject, args: JSONObject): Any? {
            val scope = HashMap<String, Any?>()
            args.keys().forEach { scope[it] = args.get(it) }
            return try { steps(r.optJSONArray("steps"), scope); null } catch (g: Give) { g.value } catch (_: Stop) { null }
        }

        fun steps(list: JSONArray?, scope: MutableMap<String, Any?>) {
            list?.list()?.filterIsInstance<JSONObject>()?.forEach { step(it, scope) }
        }

        fun step(s: JSONObject, scope: MutableMap<String, Any?>) {
            val with = (resolve(s.optJSONObject("with") ?: JSONObject(), scope) as JSONObject)
            when {
                s.has("call") -> {
                    val v = verb(s.getString("call")) ?: throw Problem("Boldly has no verb ${s.getString("call")}")
                    val out = call(v, with)
                    seen?.invoke(s, if (wasHeld) "held" else "did", if (wasHeld) v.would(with) else out)
                    s.optString("as").takeIf { it.isNotEmpty() }?.let { scope[it] = out }
                }
                s.has("run") -> {
                    val r = routine(s.getString("run")) ?: throw Problem("Boldly has no routine ${s.getString("run")}")
                    val out = routine(r, with)
                    s.optString("as").takeIf { it.isNotEmpty() }?.let { scope[it] = out }
                }
                s.has("set") -> scope[s.getString("set")] = resolve(s.opt("to"), scope)
                s.has("if") -> {
                    val yes = edge(s, holds(s.getJSONObject("if"), scope), scope)
                    seen?.invoke(s, if (yes) "yes" else "no", resolve(s.getJSONObject("if").opt("value"), scope))
                    steps(if (yes) s.optJSONArray("then") else s.optJSONArray("else"), scope)
                }
                s.has("each") -> {
                    val items = (resolve(s.get("each"), scope) as? JSONArray)?.list().orEmpty()
                    val name = s.optString("as", "item")
                    items.take(s.optInt("max", 500)).forEach { scope[name] = it; steps(s.optJSONArray("do"), scope) }
                }
                s.has("repeat") -> {
                    do steps(s.optJSONArray("repeat"), scope) while (!holds(s.optJSONObject("until") ?: JSONObject().put("op", "empty"), scope) && budget > 0)
                }
                s.has("stop") -> throw Stop()
                s.has("give") -> throw Give(resolve(s.get("give"), scope))
                s.has("try") -> try { steps(s.optJSONArray("try"), scope) } catch (e: Problem) { scope["error"] = e.message; steps(s.optJSONArray("catch"), scope) }
            }
        }

        // "for": N  the condition must hold N runs in a row before it counts;
        // "for": "2s" (s, m, h) it must hold that long, on every run between.
        // "once": true  it counts once, then not again until it stops holding;
        // "once": v  the same, or again when v changes (a new thing went down).
        // Remembered per routine between runs; Try remembers nothing.
        fun edge(s: JSONObject, yes: Boolean, scope: Map<String, Any?>): Boolean {
            if (!s.has("for") && !s.has("once")) return yes
            if (trying) return yes
            val key = names.lastOrNull().orEmpty() + "#" + s.optJSONObject("if").toString().hashCode()
            if (!yes) { memory.put("$key/n", null); memory.put("$key/since", null); memory.put("$key/v", null); return false }
            val time = (s.opt("for") as? String)?.let { t -> FOR_TIME.matchEntire(t)?.let { m -> m.groupValues[1].toLong() * when (m.groupValues[2]) { "s" -> 1000L; "m" -> 60_000L; else -> 3_600_000L } } }
            if (time != null) {
                val since = memory.get("$key/since")?.toLongOrNull() ?: now.also { memory.put("$key/since", it.toString()) }
                if (now - since < time) { due = minOf(due ?: Long.MAX_VALUE, since + time); return false }
            } else {
                val n = (memory.get("$key/n")?.toIntOrNull() ?: 0) + 1
                memory.put("$key/n", n.toString())
                if (n < s.optInt("for", 1)) return false
            }
            if (!s.has("once")) return true
            val v = resolve(s.opt("once"), scope).let { if (it is Number) "" else it.toString() }
            if (memory.get("$key/v") == v) return false
            memory.put("$key/v", v)
            return true
        }

        fun holds(c: JSONObject, scope: Map<String, Any?>): Boolean {
            val a = resolve(c.opt("value"), scope)
            val b = resolve(c.opt("than"), scope)
            fun empty(x: Any?) = x == null || x == JSONObject.NULL || x == "" || (x is JSONArray && x.length() == 0) || (x is JSONObject && x.length() == 0)
            val na = (a as? Number)?.toDouble() ?: a?.toString()?.toDoubleOrNull()
            val nb = (b as? Number)?.toDouble() ?: b?.toString()?.toDoubleOrNull()
            return when (c.optString("op")) {
                "empty" -> empty(a)
                "notEmpty" -> !empty(a)
                "==" -> if (na != null && nb != null) na == nb else a.toString() == b.toString()
                "!=" -> if (na != null && nb != null) na != nb else a.toString() != b.toString()
                ">" -> na != null && nb != null && na > nb
                ">=" -> na != null && nb != null && na >= nb
                "<" -> na != null && nb != null && na < nb
                "<=" -> na != null && nb != null && na <= nb
                else -> false
            }
        }
    }

    private class Give(val value: Any?) : Exception()
    private class Stop : Exception()

    // "$all.plants.0.id" reads from what earlier steps named; "${x.label}"
    // inside text puts the value in.
    fun resolve(v: Any?, scope: Map<String, Any?>): Any? = when (v) {
        is String -> when {
            REF.matches(v) -> path(v.drop(1), scope)
            v.contains("\${") -> TEMPLATE.replace(v) { m -> path(m.groupValues[1].substringBefore('|').trim(), scope)?.toString() ?: "" }
            else -> v
        }
        is JSONObject -> JSONObject().also { o -> v.keys().forEach { k -> o.put(k, resolve(v.get(k), scope) ?: JSONObject.NULL) } }
        is JSONArray -> JSONArray(v.list().map { resolve(it, scope) ?: JSONObject.NULL })
        else -> v
    }

    private fun path(p: String, scope: Map<String, Any?>): Any? {
        val parts = p.split('.')
        var cur: Any? = scope[parts[0]]
        for (k in parts.drop(1)) cur = when {
            k == "*" -> (cur as? JSONArray)
            cur is JSONObject -> cur.opt(k)
            cur is JSONArray -> k.toIntOrNull()?.let { cur.opt(it) } ?: JSONArray(cur.list().mapNotNull { (it as? JSONObject)?.opt(k) })
            else -> null
        }
        return cur
    }

    // ---- Asking ----------------------------------------------------------

    private val ids = AtomicInteger()
    private val waiting = HashMap<Int, Pair<CountDownLatch, Array<String?>>>()

    // Shows the approval card and waits for the answer: "no", "once" or "always".
    private fun ask(name: String, need: List<Verb>, params: JSONObject, cause: String): Boolean {
        val id = ids.incrementAndGet()
        val latch = CountDownLatch(1)
        val answer = arrayOfNulls<String>(1)
        synchronized(waiting) { waiting[id] = latch to answer }
        val lines = JSONArray(need.map { v -> if (v.name == name) v.would(params) else v.title })
        val started = runCatching {
            context.startActivity(Intent(context, ApproveActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                .putExtra("id", id).putExtra("title", title(name)).putExtra("lines", lines.toString()).putExtra("cause", cause)
                .putExtra("reads", need.all { it.reads }).putExtra("always", need.none { it.risky }))
        }.isSuccess
        if (started) latch.await(90, TimeUnit.SECONDS)
        synchronized(waiting) { waiting.remove(id) }
        val a = answer[0] ?: return false
        if (a == "no") return false
        need.filter { !it.risky }.forEach { v ->
            if (a == "always") prefs.edit().putString(v.name, "always").apply()
            else if (v.reads) prefs.edit().putString(v.name, "ok").apply()
        }
        return true
    }

    // Asked once for several actions that will run later without asking
    // (an app's rule: "turn the torch on when it's dark"). "Once" holds until
    // unpermit (the switch goes off, the app closes); "always" is kept as
    // usual. Risky actions are never covered: they ask every time.
    private val permitted = java.util.Collections.synchronizedSet(HashSet<String>())

    fun permit(names: List<String>, title: String, cause: String): Boolean {
        val need = names.distinct().mapNotNull(::verb).filter { !allowed(it) && it.name !in permitted }
        if (need.isEmpty()) return true
        if (!ask(title, need, JSONObject(), cause)) return false
        need.filter { !it.risky }.forEach { permitted.add(it.name) }
        return true
    }

    fun unpermit(names: List<String>) { permitted.removeAll(names.toSet()) }

    // A yes/no card about Boldly itself: "Save “Torch on” from Terminal?"
    fun confirm(question: String, lines: List<String>, cause: String, yes: String): Boolean {
        val id = ids.incrementAndGet()
        val latch = CountDownLatch(1)
        val answer = arrayOfNulls<String>(1)
        synchronized(waiting) { waiting[id] = latch to answer }
        val started = runCatching {
            context.startActivity(Intent(context, ApproveActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                .putExtra("id", id).putExtra("title", question).putExtra("question", question).putExtra("yes", yes)
                .putExtra("lines", JSONArray(lines).toString()).putExtra("cause", cause))
        }.isSuccess
        if (started) latch.await(90, TimeUnit.SECONDS)
        synchronized(waiting) { waiting.remove(id) }
        return answer[0] == "once"
    }

    fun remove(name: String) = File(routinesDir, "$name.cue").delete()

    // Other routines of yours that run this one.
    fun usedBy(name: String) = routines().filter { (n, r) -> n != name && Regex("\"run\":\"${Regex.escape(name)}\"").containsMatchIn(r.toString()) }.map { (n, r) -> r.optString("title", n) }

    // A routine's line under its title: what it does, never just its title again.
    fun line(name: String, r: JSONObject): String {
        val title = r.optString("title", name)
        val says = says(r)
        if (says.isNotEmpty() && !says.equals(title, true)) return says
        val first = (r.optJSONArray("steps") ?: JSONArray()).list().filterIsInstance<JSONObject>().firstNotNullOfOrNull { verb(it.optString("call")) }
        return first?.summary?.takeIf { !it.equals(title, true) } ?: ""
    }

    fun answer(id: Int, a: String) {
        synchronized(waiting) { waiting[id] }?.let { (latch, box) -> if (box[0] == null) { box[0] = a; latch.countDown() } }
    }

    // Recently run, newest first, for the top of the sheet.
    private val usedPrefs = context.getSharedPreferences("boldly-recent", Context.MODE_PRIVATE)
    private fun used(name: String) { usedPrefs.edit().putString("list", (listOf(name) + recent().filter { it != name }).take(6).joinToString("\n")).apply() }
    fun recent(): List<String> = usedPrefs.getString("list", "")!!.split("\n").filter { it.isNotEmpty() }

    // What the person has allowed, for the abilities sheet.
    fun allowance(name: String) = prefs.getString(name, null)
    fun forget(name: String) = prefs.edit().remove(name).apply()

    companion object {
        // The kit's own parts (they give {value}), and those giving {items}.
        private val FOR_TIME = Regex("^([1-9][0-9]*)([smh])$")
        private val OWN = listOf("list.", "num.", "rand.", "text.", "map.")
        private val LISTS = setOf("list.where", "list.sort", "list.first")
        private val REF = Regex("^\\$[a-z][a-zA-Z0-9]*(\\.([a-zA-Z0-9]+|\\*))*$")
        private val TEMPLATE = Regex("\\$\\{([^}]+)\\}")
        @Volatile private var one: Engine? = null
        fun of(context: Context): Engine = one ?: synchronized(this) { one ?: Engine(context.applicationContext).also { one = it } }
    }
}
