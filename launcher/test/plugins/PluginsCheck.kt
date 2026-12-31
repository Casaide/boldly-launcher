package casa.cassidy.boldly

import java.io.File

// Abilities.kt's, which needs Android.
class Problem(message: String) : Exception(message)

private var failed = 0
private fun check(what: String, ok: Boolean) { if (!ok) { failed++; println("FAIL $what") } }

private val RSS = """<?xml version="1.0" encoding="UTF-8"?>
<rss xmlns:dc="http://purl.org/dc/elements/1.1/" version="2.0"><channel>
<title><![CDATA[BBC News]]></title>
<item><title><![CDATA[Chip makers race to build smaller parts]]></title><description><![CDATA[New <b>factories</b> open &amp; prices fall.]]></description>
<link>https://www.bbc.co.uk/news/articles/aaa1</link><pubDate>Wed, 30 Dec 2026 09:12:00 GMT</pubDate><media:thumbnail width="240" height="135" url="https://ichef.bbci.co.uk/ace/standard/240/a.jpg"/></item>
<item><title>Live: Storms across the country</title><description>Updates</description><link>https://www.bbc.co.uk/news/live/bbb2</link><pubDate>Wed, 31 Dec 2026 08:00:00 GMT</pubDate></item>
<item><title>Quiz of the week</title><media:thumbnail url="http://plain.example/q.jpg"/><link>https://www.bbc.co.uk/news/quiz-ccc3</link><pubDate>Wed, 31 Dec 2026 07:00:00 GMT</pubDate></item>
<item><title>Telescope spots a new comet</title><link>https://www.bbc.co.uk/news/articles/ddd4</link><pubDate>Thu, 31 Dec 2026 06:30:00 +0000</pubDate></item>
<item><title>Telescope spots a new comet</title><link>https://www.bbc.co.uk/news/articles/ddd4?at=rss</link></item>
</channel></rss>"""

private val ATOM = """<?xml version="1.0" encoding="utf-8"?>
<feed xmlns="http://www.w3.org/2005/Atom"><title>A blog</title>
<entry><title>First post</title><link rel="alternate" href="https://example.org/1"/><link rel="enclosure" type="image/png" href="https://example.org/1.png"/><link rel="replies" href="https://example.org/1#c"/><updated>2026-12-29T10:00:00+02:00</updated><summary>Hello there</summary></entry>
</feed>"""

private val PICS = """<rss><channel><title>P</title>
<item><title>Group</title><link>https://e.org/a</link><media:group><media:content url="https://e.org/small.jpg" width="200"/><media:content url="https://e.org/big.jpg" width="1200"/></media:group></item>
<item><title>Enclosure</title><link>https://e.org/b</link><enclosure url="https://e.org/b.jpg" type="image/jpeg" length="1"/><enclosure url="https://e.org/b.mp3" type="audio/mpeg" length="1"/></item>
<item><title>In text</title><link>https://e.org/c</link><description><![CDATA[<p><img src="https://e.org/c.jpg?w=1&amp;h=2"> words</p>]]></description></item>
<item><title>Video only</title><link>https://e.org/d</link><media:content url="https://e.org/d.mp4" type="video/mp4"/></item>
</channel></rss>"""

private val EVIL = """<?xml version="1.0"?><!DOCTYPE r [<!ENTITY x SYSTEM "file:///etc/passwd">]><rss><channel><item><title>&x;</title></item></channel></rss>"""

fun main(args: Array<String>) {
    val rss = Feeds.parse(RSS)
    check("rss reads 5 stories", rss.size == 5)
    check("source from channel", rss[0].optString("source") == "BBC News")
    check("summary is plain text", rss[0].optString("summary") == "New factories open & prices fall.")
    check("RFC 822 date to ISO", rss[0].optString("when") == "2026-12-30T09:12:00Z")
    check("numeric zone date", rss[3].optString("when") == "2026-12-31T06:30:00Z")
    val kept = Feeds.pick(rss, emptyList(), listOf("/live/", "Quiz"), 15)
    check("skip drops live and quiz, repeats go: ${kept}", kept.length() == 2)
    check("newest first", kept.getJSONObject(0).optString("title") == "Telescope spots a new comet")
    check("only keeps matching", Feeds.pick(rss, listOf("chip"), emptyList(), 15).length() == 1)
    check("max", Feeds.pick(rss, emptyList(), emptyList(), 1).length() == 1)

    val atom = Feeds.parse(ATOM)
    check("atom entry", atom.size == 1 && atom[0].optString("link") == "https://example.org/1" && atom[0].optString("when") == "2026-12-29T08:00:00Z")
    check("atom source", atom[0].optString("source") == "A blog")

    check("media:thumbnail is the picture", rss[0].optString("image") == "https://ichef.bbci.co.uk/ace/standard/240/a.jpg")
    check("plain-http picture dropped", rss[2].optString("image") == "")
    check("no picture, no image field", !rss[1].has("image"))
    check("atom enclosure picture", atom[0].optString("image") == "https://example.org/1.png")
    val pics = Feeds.parse(PICS)
    check("widest of a media:group", pics[0].optString("image") == "https://e.org/big.jpg")
    check("image enclosure, not audio", pics[1].optString("image") == "https://e.org/b.jpg")
    check("first img in the text", pics[2].optString("image") == "https://e.org/c.jpg?w=1&h=2")
    check("a video isn't a picture", !pics[3].has("image"))
    check("pictures don't leak into the summary", pics[2].optString("summary") == "words")
    check("doctype refused", runCatching { Feeds.parse(EVIL) }.map { l -> l.none { it.optString("title").contains("root") } }.getOrDefault(true))
    check("iso of junk is empty", Feeds.iso("yesterday") == "")

    // The examples: plain CUE, https only, every read a feed or the plugin a site, sites have their script.
    File(args[0]).listFiles { f -> f.isDirectory }!!.sortedBy { it.name }.forEach { d ->
        val m = Cue.loose(File(d, "plugin.cue").readText())
        val site = m.optString("site")
        check("${d.name}: name matches folder", m.optString("name") == d.name)
        check("${d.name}: site is https", site.isEmpty() || site.startsWith("https://"))
        if (site.isNotEmpty()) check("${d.name}: script there", File(d, m.optString("script")).exists())
        val reads = m.optJSONObject("reads")
        reads?.keys()?.forEach { k ->
            val feed = reads.getJSONObject(k).optJSONArray("feed")
            check("${d.name}.$k: a feed or a site", (feed != null && feed.length() > 0) || site.isNotEmpty())
            if (feed != null) for (i in 0 until feed.length()) check("${d.name}.$k: feed https", feed.getString(i).startsWith("https://"))
        }
        check("${d.name}: reads or acts", (reads?.length() ?: 0) + (m.optJSONObject("acts")?.length() ?: 0) > 0)
        println("ok ${d.name}")
    }
    if (failed > 0) { println("$failed failed"); kotlin.system.exitProcess(1) }
    println("plugins: all good")
}
