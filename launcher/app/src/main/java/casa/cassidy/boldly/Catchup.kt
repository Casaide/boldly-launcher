package casa.cassidy.boldly

import org.json.JSONArray
import org.json.JSONObject

// Catch-up: the phone's notifications turned into what needs you, people
// first. Pure (no Android), so it runs and is checked on a desktop JVM
// (test/catchup).
//
// Nothing here acts or sends: it only sorts what the phone already shows.

class Message(val from: String, val text: String, val at: Long)

class Note(
    val key: String,
    val pkg: String,
    val app: String,
    val category: String = "",
    val title: String = "",
    val text: String = "",
    val big: String = "",
    val lines: List<String> = emptyList(),
    val conversation: String = "",
    val group: Boolean = false,
    val messages: List<Message> = emptyList(),
    val canReply: Boolean = false,
    val choices: List<String> = emptyList(),
    val postedAt: Long = 0,
    // A conversation Android marks as priority: never held by quiet times.
    val important: Boolean = false,
) {
    val body get() = big.ifEmpty { text }
}

object Catchup {
    private val OTP = Regex("\\b(code|otp|passcode|verification|verify|one[- ]time)\\b", RegexOption.IGNORE_CASE)
    private val DIGITS = Regex("\\d{4,8}")
    private const val OTP_TTL = 10 * 60_000L
    private val DIALERS = setOf("com.android.dialer", "com.google.android.dialer", "com.android.server.telecom", "com.samsung.android.dialer")
    private val QUIET = setOf("transport", "progress", "service", "sys", "status")
    private val MISSED = Regex("missed", RegexOption.IGNORE_CASE)
    private val MESSENGERS = setOf("com.whatsapp", "org.thoughtcrime.securesms", "org.telegram.messenger", "com.google.android.apps.messaging",
        "com.android.messaging", "com.facebook.orca", "com.discord", "com.slack", "to.holepunch.keet", "io.keet.app", "im.vector.app", "chat.simplex.app",
        "eu.siacs.conversations", "org.thunderdog.challegram", "com.samsung.android.messaging", "ch.threema.app")
    private val MAIL_APPS = setOf("com.google.android.gm", "com.microsoft.office.outlook", "eu.faircode.email", "ch.protonmail.android", "com.fsck.k9",
        "net.thunderbird.android", "me.proton.android.mail", "com.tutanota", "de.tutao.tutanota")
    private val COUNT = Regex("^\\d+ (unread|new) (messages?|chats?)$", RegexOption.IGNORE_CASE)

    fun isMail(n: Note) = n.pkg in MAIL_APPS
    // An app saying how something went ("Couldn't send", "Tap to retry"),
    // not a person writing: it reads as the app's notice, with no replies.
    private val STATUS = Regex("^\\s*(couldn.t send|could not send|failed to send|not sent|message not sent|sending( failed)?|upload failed|tap to (open|retry|try again))\\b", RegexOption.IGNORE_CASE)
    fun isStatus(n: Note) = STATUS.containsMatchIn(lastText(n))
    // Media, progress bars, system: never catch-up.
    fun noise(n: Note) = n.category in QUIET
    // A one-time code: shown while fresh, never kept.
    fun isCode(n: Note) = OTP.containsMatchIn(n.title + " " + n.body) && DIGITS.containsMatchIn(n.body)
    fun isMissedCall(n: Note) = n.pkg in DIALERS && MISSED.containsMatchIn(n.title + n.body)
    // Who it's from, as catch-up names them: the person, the group, the caller.
    fun who(n: Note) = if (isMissedCall(n)) caller(n) else name(n).ifEmpty { n.app }

    // Everything, sorted: people (with their missed calls), then what can wait.
    // Whether a group message is for you: it names you (whole word, with or
    // without @) or the app says it mentions or replies to you.
    private val FOR_ME = Regex("\\b(mentioned you|replied to you|replied to your|tagged you)\\b", RegexOption.IGNORE_CASE)
    fun namesYou(text: String, names: List<String>): Boolean =
        FOR_ME.containsMatchIn(text) || names.any { n -> n.isNotBlank() && Regex("(?<![\\p{L}\\d])@?" + Regex.escape(n.trim()) + "(?![\\p{L}\\d])", RegexOption.IGNORE_CASE).containsMatchIn(text) }

    // names: the names you go by (catchup.cue `names`).
    fun digest(notes: List<Note>, me: String = "", now: Long = System.currentTimeMillis(), names: List<String> = emptyList()): JSONObject {
        val mine = (names + me).filter { it.isNotBlank() }
        val threads = LinkedHashMap<String, MutableList<Note>>()
        val calls = LinkedHashMap<String, MutableList<Note>>()
        val mail = ArrayList<Note>()
        val fresh = JSONArray()
        var oldCodes = 0
        for (n in notes) {
            if (noise(n)) continue
            if (isMail(n)) { mail.add(n); continue }
            if (isCode(n)) {
                if (now - n.postedAt < OTP_TTL) fresh.put(JSONObject().put("app", n.app).put("key", n.key).put("at", n.postedAt)) else oldCodes++
                continue
            }
            if (isMissedCall(n)) {
                calls.getOrPut(caller(n)) { ArrayList() }.add(n); continue
            }
            val who = name(n).ifEmpty { continue }
            threads.getOrPut(n.pkg + "\u0000" + who) { ArrayList() }.add(n)
        }
        val people = ArrayList<JSONObject>()
        val groups = JSONArray()
        val apps = JSONArray()
        for ((k, list) in threads) {
            list.sortByDescending { it.postedAt }
            val latest = list[0]
            val who = k.substringAfter('\u0000')
            val count = list.sumOf { maxOf(1, it.messages.size) }
            val mentioned = list.any { n -> n.group && (namesYou(n.title + " " + n.body, mine) || n.messages.any { m -> namesYou(m.text, mine) }) }
            val o = thread(who, latest, list, count)
            when {
                isStatus(latest) -> people.add(o.put("kind", "notice").put("who", latest.app).put("reply", JSONObject.NULL).put("suggest", JSONArray()))
                list.none(::talk) -> apps.put(o)
                latest.group && !mentioned -> groups.put(o)
                latest.group -> people.add(o.put("kind", "person").put("mention", true))
                else -> people.add(o.put("kind", "person"))
            }
        }
        for ((who, list) in calls) {
            list.sortByDescending { it.postedAt }
            val n = list.sumOf { missedCount(it) }
            val keys = JSONArray(list.map { it.key })
            val same = people.firstOrNull { sameName(it.optString("who"), who) }
            val call = JSONObject().put("count", n).put("at", list[0].postedAt).put("keys", keys)
            if (same != null) same.put("calls", call).put("at", maxOf(same.optLong("at"), list[0].postedAt))
            else people.add(JSONObject().put("kind", "call").put("who", who).put("app", list[0].app).put("pkg", list[0].pkg)
                .put("at", list[0].postedAt).put("keys", keys).put("calls", call))
        }
        people.sortByDescending { it.optLong("at") }
        val sorted = sortMail(mails(mail))
        val wait = JSONObject()
            .put("mail", JSONObject().put("need", JSONArray(sorted.need.map(::mailJson))).put("receipts", sorted.receipts.size).put("skipped", sorted.bulk.size)
                .put("keys", JSONArray(mail.map { it.key }.distinct())))
            .put("groups", groups).put("apps", apps)
            .put("codes", JSONObject().put("fresh", fresh).put("old", oldCodes))
        val since = notes.minOfOrNull { it.postedAt } ?: now
        return JSONObject().put("says", sentence(people, wait)).put("since", since).put("people", JSONArray(people)).put("wait", wait)
            .put("count", people.size + groups.length() + apps.length() + mail.size)
    }

    private fun thread(who: String, latest: Note, list: List<Note>, count: Int): JSONObject {
        val msgs = if (latest.messages.isNotEmpty()) latest.messages.takeLast(4).map { JSONObject().put("from", it.from).put("text", it.text).put("at", it.at) }
            else list.take(4).reversed().map { JSONObject().put("from", "").put("text", it.body).put("at", it.postedAt) }
        val replyTo = list.firstOrNull { it.canReply }
        return JSONObject().put("who", who).put("app", latest.app).put("pkg", latest.pkg).put("at", latest.postedAt).put("count", count)
            .put("last", clip(lastText(latest))).put("messages", JSONArray(msgs)).put("keys", JSONArray(list.map { it.key }))
            .put("reply", replyTo?.key ?: JSONObject.NULL).put("open", latest.key)
            .put("suggest", JSONArray(if (replyTo != null) suggest(lastText(latest), replyTo.choices) else emptyList()))
    }

    fun lastText(n: Note) = n.messages.lastOrNull()?.text ?: n.body

    // "Maria and Teo wrote. Mum called twice."
    fun sentence(people: List<JSONObject>, wait: JSONObject): String {
        // Each name once: two chats with the same name ("Claude", "Claude")
        // read as one person writing more than once.
        val threads = people.filter { it.optString("kind") == "person" && !it.optBoolean("mention") }.map { first(it.optString("who")) }
        val wrote = threads.distinctBy { it.lowercase() }
        val named = people.filter { it.optBoolean("mention") }.map { it.optString("who") }.distinctBy { it.lowercase() }
        val notices = people.filter { it.optString("kind") == "notice" }.map { it.optString("who") }.distinct()
        val called = people.filter { it.has("calls") }
        val parts = ArrayList<String>()
        when (wrote.size) {
            0 -> {}
            1 -> parts.add("${wrote[0]} wrote${times(threads.size)}.")
            2 -> parts.add("${wrote[0]} and ${wrote[1]} wrote.")
            3 -> parts.add("${wrote[0]}, ${wrote[1]} and ${wrote[2]} wrote.")
            else -> parts.add("${wrote.size} people wrote.")
        }
        when (named.size) {
            0 -> {}
            1 -> parts.add("You're named in ${named[0]}.")
            else -> parts.add("You're named in ${named.size} groups.")
        }
        when (notices.size) {
            0 -> {}
            1 -> parts.add("${notices[0]} needs a look.")
            else -> parts.add("${notices.size} apps need a look.")
        }
        if (called.size == 1) {
            val c = called[0]; val n = c.getJSONObject("calls").optInt("count", 1)
            parts.add("${first(c.optString("who"))} called${times(n)}.")
        } else if (called.size > 1) parts.add("${called.size} missed calls.")
        val need = wait.getJSONObject("mail").getJSONArray("need").length()
        if (need > 0) parts.add(if (need == 1) "One email needs you." else "$need emails need you.")
        if (parts.isEmpty()) return if (wait.getJSONArray("groups").length() + wait.getJSONArray("apps").length() > 0) "Nothing needs you." else "All caught up."
        return parts.joinToString(" ")
    }

    private fun times(n: Int) = when (n) { 1 -> ""; 2 -> " twice"; else -> " $n times" }

    private fun first(who: String) = who.trim().split(Regex("\\s+")).first()

    fun clip(s: String, n: Int = 120): String {
        val t = s.replace(Regex("\\s+"), " ").trim()
        return if (t.length > n) t.take(n - 1) + "…" else t
    }

    private fun name(n: Note): String {
        val raw = if (n.group) n.conversation.ifEmpty { n.title } else n.title
        val who = if (COUNT.matches(raw)) n.conversation.ifEmpty { n.app } else raw
        return who.replace(Regex("\\s*\\(\\d+ (new )?messages?\\)$", RegexOption.IGNORE_CASE), "").replace(Regex(":\\s*$"), "").trim()
    }

    // The dialer says "Missed call" in the title and the caller in the text,
    // or "Missed call from Mum", or "2 missed calls" with the caller below.
    private fun caller(n: Note): String {
        Regex("missed calls? from (.+)", RegexOption.IGNORE_CASE).find(n.title)?.let { return it.groupValues[1].trim() }
        val t = n.text.trim()
        return if (t.isNotEmpty() && !MISSED.containsMatchIn(t)) t else n.title.ifEmpty { "Someone" }
    }

    private fun missedCount(n: Note) = Regex("(\\d+) missed calls", RegexOption.IGNORE_CASE).find(n.title + " " + n.body)?.groupValues?.get(1)?.toInt() ?: 1

    private fun sameName(a: String, b: String) = a.equals(b, ignoreCase = true) || (a.isNotBlank() && b.isNotBlank() && first(a).equals(first(b), ignoreCase = true) && (a.trim().contains(' ') xor b.trim().contains(' ')))

    fun talks(n: Note) = talk(n)
    private fun talk(n: Note) = n.category == "msg" || n.category == "call" || n.messages.isNotEmpty() || n.pkg in MESSENGERS

    // ---- quick replies (replies.js) ----
    private val YESNO = Regex("\\b(are|is|do|does|can|could|will|would|shall|still on|free|ok|okay)\\b")
    // The last sentence that asks something: "Are we still on? I can do 1" asks "are we still on?".
    private fun question(t: String) = Regex("[^.!?]*\\?").findAll(t).lastOrNull()?.value

    fun suggest(text: String, choices: List<String> = emptyList()): List<String> {
        if (choices.isNotEmpty()) return choices.take(3)
        val t = text.lowercase()
        return when {
            question(t)?.let { YESNO.containsMatchIn(it) } == true -> listOf("Yes", "No, sorry", "Let me check")
            Regex("\\b(where are you|eta|how long)\\b").containsMatchIn(t) -> listOf("On my way", "10 minutes", "Running late")
            Regex("\\b(thanks|thank you|thx)\\b").containsMatchIn(t) -> listOf("Any time", "👍")
            Regex("\\b(call me|ring me)\\b").containsMatchIn(t) -> listOf("Calling in a minute", "Can't talk now, text?")
            else -> listOf("👍", "Ok", "Talk later")
        }
    }

    // ---- email (mail.js) ----
    class Mail(val key: String, val app: String, val from: String, val subject: String, val snippet: String)
    class Sorted(val need: List<Mail>, val receipts: List<Mail>, val bulk: List<Mail>)

    private val NEEDS = Regex("\\b(due|deadline|by (monday|tuesday|wednesday|thursday|friday|saturday|sunday|tomorrow|today|eod)|sign|signature|invoice|payment|overdue|appointment|confirm|repair|urgent|asap|action required|reply|respond|can you|could you|please)\\b|\\?", RegexOption.IGNORE_CASE)
    private val RECEIPT = Regex("\\b(receipt|order|shipped|dispatched|delivered|delivery|booking confirmation|your code|verification|sign[- ]in|security alert)\\b", RegexOption.IGNORE_CASE)
    private val BULK = Regex("\\b(newsletter|unsubscribe|digest|weekly|webinar|deal|deals|% off|sale|offer|promo|no-?reply|noreply|marketing)\\b", RegexOption.IGNORE_CASE)

    fun mails(notes: List<Note>): List<Mail> = notes.flatMap { n ->
        when {
            n.lines.isNotEmpty() -> n.lines.map { l ->
                val parts = l.split(Regex("\\s{2,}|\u2002|\u2003| — | - "), limit = 2)
                Mail(n.key, n.app, parts[0].trim(), parts.getOrNull(1)?.trim()?.ifEmpty { null } ?: l, "")
            }
            Regex("^\\d+ new (messages|emails)$", RegexOption.IGNORE_CASE).matches(n.title) -> emptyList()
            else -> listOf(Mail(n.key, n.app, n.title, n.text, if (n.body.startsWith(n.text)) n.body.drop(n.text.length).trim() else n.body))
        }
    }

    fun sortMail(list: List<Mail>, known: (String) -> Boolean = { false }): Sorted {
        val need = ArrayList<Mail>(); val receipts = ArrayList<Mail>(); val bulk = ArrayList<Mail>()
        for (m in list) {
            val all = "${m.from} ${m.subject} ${m.snippet}"
            when {
                BULK.containsMatchIn(all) && !known(m.from) -> bulk.add(m)
                RECEIPT.containsMatchIn(all) -> receipts.add(m)
                known(m.from) || NEEDS.containsMatchIn(all) -> need.add(m)
                else -> bulk.add(m)
            }
        }
        return Sorted(need, receipts, bulk)
    }

    private fun mailJson(m: Mail) = JSONObject().put("from", m.from).put("subject", m.subject).put("app", m.app).put("key", m.key)

    // What "Sum up with <agent>" would share: only the people picked, as plain
    // text the person sees in full before anything leaves Boldly.
    fun shareText(d: JSONObject, picked: Set<String>): String {
        val sb = StringBuilder("Catch me up on these, short, and say what needs an answer.\n")
        val people = d.getJSONArray("people")
        for (i in 0 until people.length()) {
            val p = people.getJSONObject(i)
            val who = p.optString("who")
            if (who !in picked) continue
            val msgs = p.optJSONArray("messages")
            if (msgs != null && msgs.length() > 0) {
                val texts = (0 until msgs.length()).joinToString(" / ") { msgs.getJSONObject(it).optString("text").replace('\n', ' ') }
                sb.append("$who (${p.optString("app")}): $texts\n")
            }
            p.optJSONObject("calls")?.let { sb.append("$who: ${it.optInt("count", 1)} missed call${if (it.optInt("count", 1) > 1) "s" else ""}\n") }
        }
        return sb.toString().trimEnd()
    }
}
