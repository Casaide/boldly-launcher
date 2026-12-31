package casa.cassidy.boldly

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.time.OffsetDateTime
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

// News feeds (RSS and Atom) for feed plugins: fetch, read, keep only what
// the plugin asked for. Plain Java, so it runs in tests on a desktop JVM.
object Feeds {
    // One story: {title, link, summary, when (ISO, "" if the feed gives none), source,
    // and image when the feed names a picture for it}.
    fun parse(xml: String, fallbackSource: String = ""): List<JSONObject> {
        val f = DocumentBuilderFactory.newInstance()
        // No DOCTYPEs or outside entities: a feed is someone else's file.
        runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { f.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { f.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        f.isExpandEntityReferences = false
        f.isNamespaceAware = false
        val doc = f.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray()))
        val root = doc.documentElement
        val atom = root.tagName.substringAfter(':') == "feed"
        val source = (if (atom) first(root, "title") else root.getElementsByTagName("channel").item(0)?.let { first(it as Element, "title") })?.ifEmpty { null } ?: fallbackSource
        val nodes = root.getElementsByTagName(if (atom) "entry" else "item")
        return (0 until nodes.length).map { i ->
            val e = nodes.item(i) as Element
            val link = if (atom) children(e, "link").let { ls -> (ls.firstOrNull { it.getAttribute("rel").let { r -> r.isEmpty() || r == "alternate" } } ?: ls.firstOrNull())?.getAttribute("href").orEmpty() } else first(e, "link")
            val summary = listOf("description", "summary", "content").firstNotNullOfOrNull { first(e, it).ifEmpty { null } }.orEmpty()
            val date = listOf("pubDate", "published", "updated", "dc:date").firstNotNullOfOrNull { first(e, it).ifEmpty { null } }.orEmpty()
            JSONObject().put("title", plain(first(e, "title"))).put("link", link.trim()).put("summary", plain(summary).let { if (it.length > 240) it.take(237).trimEnd() + "…" else it })
                .put("when", iso(date)).put("source", source)
                .apply { picture(e, summary)?.let { put("image", it) } }
        }.filter { it.optString("title").isNotEmpty() }
    }

    // What the plugin keeps: only stories naming one of only (if any), none
    // naming one of skip, no repeats (same link or title), newest first.
    fun pick(stories: List<JSONObject>, only: List<String>, skip: List<String>, max: Int): JSONArray {
        val seen = HashSet<String>()
        fun has(s: JSONObject, words: List<String>) = words.any { w -> s.optString("title").contains(w, true) || s.optString("summary").contains(w, true) || s.optString("link").contains(w, true) }
        return JSONArray(stories.asSequence()
            .filter { (only.isEmpty() || has(it, only)) && !has(it, skip) }
            .filter { seen.add(it.optString("link").ifEmpty { it.optString("title") }) && seen.add(it.optString("title").lowercase()) }
            .sortedByDescending { it.optString("when") }
            .take(max.coerceIn(1, 100)).toList())
    }

    // A feed's text: https only, 10 s, 2 MB at most, redirects only to https.
    fun fetch(url: String): String {
        var at = URL(url)
        repeat(4) {
            if (at.protocol != "https") throw Problem("Feeds must be https: $at")
            val c = (at.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000; readTimeout = 10_000; instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Boldly (feed reader)")
                setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml")
            }
            try {
                when (c.responseCode) {
                    in 200..299 -> return c.inputStream.use { s ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(16_384)
                        while (true) {
                            val n = s.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            if (out.size() > 2_000_000) throw Problem("That feed is too big")
                        }
                        out.toByteArray().decodeToString()
                    }
                    301, 302, 303, 307, 308 -> at = URL(at, c.getHeaderField("Location") ?: throw Problem("That feed moved without saying where"))
                    else -> throw Problem("The feed said ${c.responseCode}: $at")
                }
            } finally { c.disconnect() }
        }
        throw Problem("That feed moved too many times")
    }

    // A story's picture, the way feeds say it: media:thumbnail or media:content,
    // an image enclosure, an Atom enclosure link, else the first <img> in its text.
    // The widest one wins. https only.
    private fun picture(e: Element, text: String): String? {
        val found = ArrayList<Pair<String, Int>>()
        fun add(url: String, w: String) { if (url.startsWith("https://")) found += url.trim() to (w.toIntOrNull() ?: 0) }
        children(e, "media:group").forEach { g -> children(g, "media:content").forEach { add(it.getAttribute("url"), it.getAttribute("width")) } }
        children(e, "media:thumbnail").forEach { add(it.getAttribute("url"), it.getAttribute("width")) }
        children(e, "media:content").filter { it.getAttribute("medium").let { m -> m.isEmpty() || m == "image" } && !it.getAttribute("type").let { t -> t.isNotEmpty() && !t.startsWith("image/") } }
            .forEach { add(it.getAttribute("url"), it.getAttribute("width")) }
        children(e, "enclosure").filter { it.getAttribute("type").startsWith("image/") }.forEach { add(it.getAttribute("url"), "") }
        children(e, "link").filter { it.getAttribute("rel") == "enclosure" && it.getAttribute("type").startsWith("image/") }.forEach { add(it.getAttribute("href"), "") }
        if (found.isEmpty()) Regex("<img[^>]+src=[\"']([^\"']+)").find(text)?.let { add(it.groupValues[1].replace("&amp;", "&"), "") }
        return found.maxByOrNull { it.second }?.first
    }

    private fun children(e: Element, tag: String): List<Element> {
        val out = ArrayList<Element>()
        var n = e.firstChild
        while (n != null) { if (n is Element && n.tagName == tag) out += n; n = n.nextSibling }
        return out
    }

    private fun first(e: Element, tag: String) = children(e, tag).firstOrNull()?.textContent?.trim().orEmpty()

    // Text without tags or entities, on one line.
    fun plain(s: String): String = s.replace(Regex("<[^>]*>"), " ")
        .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&")
        .replace(Regex("\\s+"), " ").trim()

    private val RFC822 = listOf("EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz", "dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm Z")

    // Any feed date as ISO 8601 in UTC, so newest-first is a text sort; "" if unreadable.
    fun iso(s: String): String {
        if (s.isEmpty()) return ""
        runCatching { return OffsetDateTime.parse(s).toInstant().toString() }
        RFC822.forEach { p -> runCatching { return SimpleDateFormat(p, Locale.US).parse(s)!!.toInstant().toString() } }
        return ""
    }
}
