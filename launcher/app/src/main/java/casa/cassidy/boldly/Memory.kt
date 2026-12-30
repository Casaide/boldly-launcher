package casa.cassidy.boldly

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// Memory: the few messages worth keeping past catch-up's three days, so
// "what did the plumber say about the boiler?" has an answer months later.
// Nobody files anything: a message is kept when it holds a price, a day or
// time, a promise, a phone number or an address, and it's kept whole, so the
// answer is always the original words. Off until the person turns it on
// (catchup.cue `remember`, in days). Only on this phone, in Boldly's private
// no-backup files; never codes, never an app hidden from catch-up, never
// newsletters. Pure (no Android): test/catchup checks it on a desktop JVM.

class Fact(val kind: String, val said: String) {
    fun json(): JSONObject = JSONObject().put("kind", kind).put("said", said)
    companion object { fun of(o: JSONObject) = Fact(o.optString("kind"), o.optString("said")) }
}

class Kept(val id: String, val pkg: String, val app: String, val who: String, val text: String, val at: Long, val facts: List<Fact>) {
    fun json(): JSONObject = JSONObject().put("id", id).put("pkg", pkg).put("app", app).put("who", who).put("text", text).put("at", at)
        .put("facts", JSONArray(facts.map { it.json() }))

    companion object {
        fun of(o: JSONObject) = Kept(o.optString("id"), o.optString("pkg"), o.optString("app"), o.optString("who"), o.optString("text"), o.optLong("at"),
            o.optJSONArray("facts")?.let { a -> (0 until a.length()).map { Fact.of(a.getJSONObject(it)) } }.orEmpty())
    }
}

object Facts {
    private const val I = "(?i)"
    private const val NUM = "\\d{1,3}(?:[,.]\\d{3})*(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?"
    private val MONEY = Regex("$I(?:[£€$]\\s?(?:$NUM)(?:\\s?k\\b)?|(?:$NUM)\\s?(?:pounds|quid|euros?|dollars|лв\\.?|leva|lev|bgn|eur|gbp|usd)(?![\\p{L}\\d]))")
    private const val DAYS = "monday|tuesday|wednesday|thursday|friday|saturday|sunday|mon|tues?|wed|thurs?|fri|sat|sun"
    private const val MONTHS = "january|february|march|april|may|june|july|august|september|october|november|december|jan|feb|mar|apr|jun|jul|aug|sept?|oct|nov|dec"
    private val WHEN = listOf(
        // Thursday at 10, next Tuesday, tomorrow morning
        Regex("$I\\b(?:(?:this|next|on)\\s+)?(?:$DAYS|today|tonight|tomorrow)\\b(?:\\s+(?:morning|afternoon|evening|night))?(?:\\s+(?:at\\s+)?\\d{1,2}(?:[:.]\\d{2})?\\s?(?:am|pm)?)?"),
        // 12th January, 12 Jan, January 12th
        Regex("$I\\b\\d{1,2}(?:st|nd|rd|th)?\\s+(?:of\\s+)?(?:$MONTHS)\\b(?:\\s+\\d{4})?|\\b(?:$MONTHS)\\s+\\d{1,2}(?:st|nd|rd|th)?\\b(?:,?\\s+\\d{4})?"),
        // 12/01, 12.01.2027
        Regex("\\b\\d{1,2}[/.]\\d{1,2}(?:[/.]\\d{2,4})?\\b"),
        // 10am, 10:30, at 3, half 2
        Regex("$I\\b\\d{1,2}(?:[:.]\\d{2})?\\s?(?:am|pm)\\b|\\b(?:[01]?\\d|2[0-3]):[0-5]\\d\\b|\\bat\\s+(?:half\\s+)?\\d{1,2}(?:[:.]\\d{2})?(?:\\s?(?:am|pm))?\\b(?!\\s*(?:%|percent|people|of\\b))|\\bnext\\s+(?:week|month|year)\\b|\\bin\\s+\\d+\\s+(?:days?|weeks?|months?)\\b"),
    )
    private val PROMISE = Regex("$I\\b(?:(?:i|we|he|she|they)'?ll|(?:i|we|he|she|they) will|i can|we can|i'?m going to|booked|confirmed|guarantee[ds]?|guaranteed|warranty|promise[ds]?|due|deadline|expires?|renewal|renews?|will (?:come|send|be|do|fix|call|pay|bring|drop|book|sort|arrive|deliver|return))\\b[^.!?\\n]{0,60}")
    private val PHONE = Regex("(?<![\\d£€$])\\+?\\d[\\d\\s-]{8,14}\\d(?![\\d%])")
    private val PLACE = Regex("$I\\b\\d{1,4}[a-z]?\\s+(?:[a-z]+\\s){0,3}(?:street|st|road|rd|avenue|ave|lane|ln|close|drive|dr|way|place|pl|crescent|court|ct|square|sq|terrace|grove|hill|gardens)\\b|\\b[A-Z]{1,2}\\d[A-Z\\d]?\\s?\\d[A-Z]{2}\\b")
    // Newsletters and sales are full of prices and days, none of them yours.
    private val BULK = Regex("$I\\b(?:newsletter|unsubscribe|webinar|% off|sale ends|promo|discount code|limited time|deal of|special offer|black friday)\\b")

    // What's worth keeping in one message, in the order it says it.
    fun of(text: String): List<Fact> {
        if (text.isBlank() || BULK.containsMatchIn(text)) return emptyList()
        val found = ArrayList<Pair<Int, Fact>>()
        val taken = ArrayList<IntRange>()
        // A promise may hold the day it's for ("I'll come Thursday"): both count.
        fun add(kind: String, r: Regex, overlap: Boolean = false) = r.findAll(text).forEach { m ->
            val said = m.value.trim().trimEnd(',', ';', ':')
            if (said.length < 2 || (!overlap && taken.any { it.first <= m.range.last && m.range.first <= it.last })) return@forEach
            if (!overlap) taken += m.range
            found += m.range.first to Fact(kind, said)
        }
        add("money", MONEY)
        add("phone", PHONE)
        add("place", PLACE)
        WHEN.forEach { add("when", it) }
        add("promise", PROMISE, overlap = true)
        return found.sortedBy { it.first }.map { it.second }.distinctBy { it.kind + it.said.lowercase() }.take(6)
    }

    // A question's words for finding: "what did the plumber say about the boiler" -> plumber, boiler.
    private val SKIP = setOf("what", "whats", "what's", "did", "does", "do", "the", "a", "an", "say", "said", "says", "tell", "told", "me", "about", "when", "was",
        "is", "are", "were", "how", "much", "my", "our", "for", "of", "to", "on", "in", "at", "with", "from", "and", "or", "it", "that", "this", "we", "i", "you",
        "he", "she", "they", "him", "her", "them", "his", "their", "who", "which", "where", "why", "any", "anything", "last", "remember", "again", "there", "be")
    fun words(q: String) = Regex("[\\p{L}\\d£€$]+").findAll(q.lowercase()).map { it.value }.filter { it !in SKIP && (it.length > 1 || it[0].isDigit()) }.toList()

    // What kind of answer the question wants: "how much" wants a price.
    fun wants(q: String): Set<String> {
        val t = q.lowercase()
        return buildSet {
            if (Regex("\\b(how much|price|cost|costs|quote|charge|pay|paid|owe|bill)\\b").containsMatchIn(t)) add("money")
            if (Regex("\\b(when|what time|which day|day|date|time)\\b").containsMatchIn(t)) add("when")
            if (Regex("\\b(number|phone|call)\\b").containsMatchIn(t)) add("phone")
            if (Regex("\\b(where|address)\\b").containsMatchIn(t)) add("place")
            if (Regex("\\b(promise|promised|said they|warranty|guarantee)\\b").containsMatchIn(t)) add("promise")
        }
    }
}

class Memory(private val file: File) {
    companion object {
        const val DAY = 24 * 3_600_000L
        const val MOST = 2000
        const val MAX_DAYS = 3650

        // What one catch-up entry leaves in memory, or null when it holds nothing worth keeping.
        fun keep(s: Seen): Kept? {
            if (s.call) return null
            val facts = Facts.of(s.text)
            return if (facts.isEmpty()) null else Kept(s.id, s.pkg, s.app, s.who, s.text, s.at, facts)
        }

        fun prune(list: List<Kept>, now: Long, days: Int, hide: Set<String>) =
            if (days <= 0) emptyList()
            else list.filter { now - it.at < days * DAY && it.at <= now + 60_000L && it.pkg !in hide }.sortedByDescending { it.at }.take(MOST)

        private fun stem(w: String) = w.removeSuffix("'s").let { if (it.length > 4) it.removeSuffix("es").removeSuffix("s").removeSuffix("ing").removeSuffix("ed") else it }
        private fun same(a: String, b: String) = a == b || (a.length >= 4 && b.length >= 4 && (stem(a) == stem(b) || (a.length >= 5 && b.startsWith(a)) || (b.length >= 5 && a.startsWith(b))))

        // The kept messages that answer a question, best first. Every word must
        // be found (in who, the app or the message); what kind of answer it
        // wants, and how recent, decide between them.
        fun find(list: List<Kept>, q: String, most: Int = 10): List<Kept> {
            val want = Facts.wants(q)
            val words = Facts.words(q).filter { w -> w !in setOf("price", "cost", "costs", "quote", "time", "date", "day", "number", "phone", "address", "much") || want.isEmpty() }
            if (words.isEmpty() && want.isEmpty()) return list.take(most)
            return list.mapNotNull { k ->
                val hay = Facts.words(k.who + " " + k.app + " " + k.text)
                val hit = words.count { w -> hay.any { same(w, it) } }
                if (words.isNotEmpty() && hit < words.size && (words.size < 3 || hit < words.size - 1)) return@mapNotNull null
                val kinds = k.facts.count { it.kind in want }
                if (words.isEmpty() && kinds == 0) return@mapNotNull null
                Triple(k, hit * 10 + (if (kinds > 0) 5 else 0), k.at)
            }.sortedWith(compareByDescending<Triple<Kept, Int, Long>> { it.second }.thenByDescending { it.third }).take(most).map { it.first }
        }
    }

    @Synchronized
    fun read(now: Long = System.currentTimeMillis(), days: Int = MAX_DAYS, hide: Set<String> = emptySet()): List<Kept> {
        val all = runCatching { JSONArray(file.readText()) }.getOrNull() ?: return emptyList()
        return prune((0 until all.length()).mapNotNull { runCatching { Kept.of(all.getJSONObject(it)) }.getOrNull() }, now, days, hide)
    }

    @Synchronized
    fun add(entries: List<Seen>, days: Int, now: Long = System.currentTimeMillis(), hide: Set<String> = emptySet()) {
        if (days <= 0) return
        val fresh = entries.filter { it.pkg !in hide }.mapNotNull(::keep)
        if (fresh.isEmpty()) return
        val have = read(now, days, hide)
        val ids = have.mapTo(HashSet()) { it.id }
        val new = fresh.filter { it.id !in ids }
        if (new.isNotEmpty()) save(prune(have + new, now, days, hide))
    }

    // Shorter keeping, or an app hidden: what's now outside goes at once.
    @Synchronized
    fun tidy(days: Int, now: Long = System.currentTimeMillis(), hide: Set<String> = emptySet()) {
        if (days <= 0) return forgetAll()
        if (file.exists()) save(read(now, days, hide))
    }

    @Synchronized
    fun forget(id: String, now: Long = System.currentTimeMillis()) = save(read(now).filter { it.id != id })

    @Synchronized
    fun forgetWho(who: String, now: Long = System.currentTimeMillis()) = save(read(now).filter { !it.who.equals(who, ignoreCase = true) })

    @Synchronized
    fun forgetAll() { file.delete() }

    private fun save(list: List<Kept>) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        tmp.writeText(JSONArray(list.map { it.json() }).toString())
        tmp.renameTo(file)
    }
}
