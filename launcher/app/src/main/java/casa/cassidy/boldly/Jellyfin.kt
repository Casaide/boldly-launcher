package casa.cassidy.boldly

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// A Jellyfin server as Boldly capabilities: carry on watching, what's new,
// films, series and their episodes, and playing one on this phone. The
// names and shapes are the media.* ones Boldly's Jellyfin plugin has, so
// routines written for it work here.
//
// The phone talks to the server itself (over Tailscale or the home
// network). Its address and the sign-in token are typed in on the phone
// (MediaLinkActivity) and kept only in Boldly's private storage, sealed
// with a key in Android's keystore: never in the Boldly folder, a log, a
// result or an error. Results name pictures as "jf:<id>:<kind>:<tag>",
// which only Pictures turns into a request. The password is sent once, to
// sign in, and never kept.
class Jellyfin private constructor(private val context: Context) {
    companion object {
        @Volatile private var one: Jellyfin? = null
        fun of(context: Context) = one ?: synchronized(this) { one ?: Jellyfin(context.applicationContext).also { one = it } }
        const val TICKS = 10_000_000L
    }

    // ---- The account, sealed ------------------------------------------------------

    class Account(val url: String, val token: String, val user: String, val name: String, val server: String)

    private val prefs = context.getSharedPreferences("boldly-media", Context.MODE_PRIVATE)
    @Volatile private var held: Account? = null
    // Read from the sealed copy when first needed, and again if that failed
    // (the key store can be locked just after the phone starts).
    private var account: Account?
        get() = held ?: runCatching { load() }.onFailure { trouble = "The saved link couldn't be opened (${it.javaClass.simpleName})" }.getOrNull()?.also { held = it }
        set(v) { held = v }
    // The last thing that went wrong with the link, for Videos to show.
    @Volatile var trouble = ""

    val linked get() = account != null
    val who get() = account?.let { "${it.name} on ${it.server}" }

    // One id for this phone, so Jellyfin lists it as one device.
    val device: String = prefs.getString("device", null) ?: UUID.randomUUID().toString().also { prefs.edit().putString("device", it).apply() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("boldly-media", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("boldly-media", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }

    private fun load(): Account? {
        val sealed = prefs.getString("account", null) ?: return null
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12)) }
        val o = JSONObject(String(c.doFinal(bytes, 12, bytes.size - 12)))
        return Account(o.getString("url"), o.getString("token"), o.getString("user"), o.optString("name"), o.optString("server", "Jellyfin"))
    }

    private fun save(a: Account) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val body = c.doFinal(JSONObject().put("url", a.url).put("token", a.token).put("user", a.user).put("name", a.name).put("server", a.server).toString().toByteArray())
        prefs.edit().putString("account", Base64.encodeToString(c.iv + body, Base64.NO_WRAP)).commit()
        account = a; trouble = ""
    }

    fun unlink() {
        val a = account
        prefs.edit().remove("account").commit()
        account = null; trouble = ""
        // Nothing of the library stays on the phone once unlinked.
        Keep.of(context).clear(); laterPrefs.edit().clear().apply()
        casa.cassidy.boldly.kit.AppActivity.forget(context, "videos")
        java.io.File(context.cacheDir, "boldly-pictures").deleteRecursively()
        // Tell the server this phone signed out, so its token stops working.
        if (a != null) Thread { runCatching { call(a.url, "POST", "/Sessions/Logout", a.token) } }.start()
    }

    // ---- Talking to the server ------------------------------------------------------

    private fun header(token: String?): String {
        val dev = (Build.MODEL ?: "Phone").replace("\"", "")
        return "MediaBrowser Client=\"Boldly\", Device=\"$dev\", DeviceId=\"$device\", Version=\"0.1\"" + (token?.let { ", Token=\"$it\"" } ?: "")
    }

    // The headers the player sends with every request for the video.
    fun headers(): Map<String, String> = mapOf("Authorization" to header(need().token))

    fun url(path: String) = need().url + path

    private fun need(): Account = account ?: throw Problem("Link your Jellyfin first")

    // Every failure becomes a plain sentence that never names the server.
    private fun call(base: String, method: String, path: String, token: String?, body: JSONObject? = null): String {
        val c = try { URL(base + path).openConnection() as HttpURLConnection } catch (e: Exception) { throw Problem("That server address doesn't look right") }
        try {
            // The first connection over Tailscale can take a while to set up.
        c.requestMethod = method; c.connectTimeout = 15000; c.readTimeout = 20000
            c.setRequestProperty("Authorization", header(token)); c.setRequestProperty("Accept", "application/json")
            if (body != null) {
                c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = try { c.responseCode } catch (e: Exception) { throw Problem(why(e)) }
            if (code == 403 && token != null) { lastDetail = "HTTP 403 for ${path.substringBefore('?')}"; throw Problem("Jellyfin doesn't let this account do that") }
            if (code == 401 || code == 403) {
                // Kept linked: unlinking is the person's choice, and the reason stays on screen.
                lastDetail = "HTTP $code for ${path.substringBefore('?')}"
                if (token != null) trouble = "Jellyfin didn't accept this phone's sign-in ($lastDetail). If it keeps happening, unlink and link again."
                throw Problem(if (token == null) "Jellyfin said no to that name and password" else trouble)
            }
            if (code !in 200..299) lastDetail = "HTTP $code ${c.responseMessage.orEmpty()} for ${path.substringBefore('?')}"
            if (code == 404) throw Problem("Jellyfin doesn't have that")
            if (code !in 200..299) throw Problem("Jellyfin couldn't do that just now")
            return c.inputStream.use { String(it.readBytes()) }
        } catch (e: Problem) { throw e }
        catch (e: Exception) { throw Problem(why(e)) }
        finally { c.disconnect() }
    }

    // The last failure exactly as Android gave it, for the Link screen's
    // Copy details only: it can name the server, so it never goes into a
    // result, an error or the log.
    @Volatile var lastDetail = ""
        private set

    // Which step failed, in words, with what to try next. Never the address itself.
    private fun why(e: Exception): String {
        lastDetail = generateSequence(e as Throwable) { it.cause }.take(4).joinToString("\ncaused by ") { "${it.javaClass.name}: ${it.message}" }
        return plain(e)
    }

    private fun plain(e: Exception): String = when (e) {
        // The lookup itself refused: Android or a VPN keeps Boldly off the network.
        is java.net.UnknownHostException if generateSequence(e as Throwable) { it.cause }.any { it.message?.contains("ECONNREFUSED") == true || it.message?.contains("EACCES") == true } ->
            "The phone isn't letting Boldly use the network. In Tailscale's split tunnelling, include Boldly (or all apps), and check Boldly's network access in Android's settings."
        is java.net.UnknownHostException -> "The phone can't find that name. Is Tailscale connected, with MagicDNS on? Check the spelling too."
        is java.net.SocketTimeoutException -> "The server didn't answer in time. Is it on, and is Tailscale connected on both?"
        is java.net.ConnectException, is java.net.NoRouteToHostException -> "Nothing answered at that address. Is Jellyfin running there, and is the port right?"
        is javax.net.ssl.SSLHandshakeException, is java.security.cert.CertificateException -> "The server's certificate wasn't accepted. Try http:// with the port instead, or check the name matches the certificate."
        is javax.net.ssl.SSLException -> "The secure connection failed. If the address has a port, try http:// instead of https://."
        is SecurityException -> "Android won't let Boldly use the network. Check Boldly's Network permission in Android's settings."
        else -> "Can't reach your Jellyfin (${e.javaClass.simpleName}). Is the phone on Tailscale or at home?"
    }

    private fun get(path: String): String { val a = need(); return call(a.url, "GET", path, a.token) }
    private fun post(path: String, body: JSONObject? = null) { val a = need(); call(a.url, "POST", path, a.token, body) }
    private fun delete(path: String) { val a = need(); call(a.url, "DELETE", path, a.token) }
    private fun obj(path: String) = JSONObject(get(path))
    private fun q(s: String) = URLEncoder.encode(s, "UTF-8")

    // ---- Linking -----------------------------------------------------------------------

    // "server:8096", "http://server:8096/", "https://media.example.ts.net" -> a base URL.
    fun base(typed: String): String {
        var s = typed.trim().trimEnd('/')
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
        if (!Regex("^https?://[^/\\s]+(:\\d+)?(/[^\\s]*)?$").matches(s)) throw Problem("That server address doesn't look right")
        return s
    }

    class Server(val base: String, val name: String, val quick: Boolean)

    // The ways an address might have been meant, as typed first: behind
    // Tailscale Serve or a proxy, Jellyfin answers on https with no port;
    // on its own, on http at 8096.
    fun guesses(typed: String): List<String> {
        val b = base(typed)
        val scheme = b.substringBefore("://"); val rest = b.substringAfter("://")
        val host = rest.substringBefore('/').substringBefore(':'); val path = rest.substringAfter('/', "").let { if (it.isEmpty()) "" else "/$it" }
        val port = Regex(":(\\d+)").find(rest.substringBefore('/'))?.groupValues?.get(1)
        val said = typed.trim().startsWith("http")
        return listOfNotNull(
            b,
            if (port != null) "$scheme://$host$path" else null,
            if (!said || scheme == "http") "https://$host$path" else null,
            if (port == null) "http://$host:8096$path" else null,
            if (scheme == "https" && port != null) "http://$host:$port$path" else null,
        ).distinct()
    }

    // The server's own name, and whether it takes Quick Connect codes. Needs no account.
    fun find(typed: String): Server {
        var first: Problem? = null
        val tried = StringBuilder()
        for (b in guesses(typed)) {
            lastDetail = ""
            val text = try { call(b, "GET", "/System/Info/Public", null) }
                catch (e: Problem) {
                    // Something answered, but not as Jellyfin does.
                    val p = if (e.message == "Jellyfin doesn't have that" || e.message == "Jellyfin couldn't do that just now") Problem("Something answers at that address, but it isn't Jellyfin. Check the address.") else e
                    if (first == null) first = p
                    tried.append(b).append("\n  ").append(lastDetail.ifEmpty { p.message }).append('\n'); continue
                }
            val info = runCatching { JSONObject(text) }.getOrNull()
            if (info == null) lastDetail = "Not JSON: " + text.take(160)
            if (info == null || (!info.has("Id") && !info.has("ServerName"))) {
                if (first == null) first = Problem("Something answers at that address, but it isn't Jellyfin. Check the address.")
                tried.append(b).append("\n  ").append(lastDetail.ifEmpty { "answered without a Jellyfin id" }).append('\n'); continue
            }
            val quick = runCatching { call(b, "GET", "/QuickConnect/Enabled", null).trim() == "true" }.getOrDefault(false)
            return Server(b, info.optString("ServerName", "Jellyfin"), quick)
        }
        lastDetail = tried.toString().trim()
        throw first ?: Problem("That isn't a Jellyfin server")
    }

    fun signIn(s: Server, user: String, password: String) {
        val res = JSONObject(call(s.base, "POST", "/Users/AuthenticateByName", null, JSONObject().put("Username", user).put("Pw", password)))
        keep(s, res)
    }

    // Quick Connect: a code to approve in Jellyfin on another screen; no password on this phone.
    fun quickStart(s: Server): Pair<String, String> {
        val o = JSONObject(call(s.base, "POST", "/QuickConnect/Initiate", null))
        return o.getString("Code") to o.getString("Secret")
    }

    // True once the code was approved (and this phone is signed in), false while waiting.
    fun quickCheck(s: Server, secret: String): Boolean {
        val o = JSONObject(call(s.base, "GET", "/QuickConnect/Connect?secret=${q(secret)}", null))
        if (!o.optBoolean("Authenticated")) return false
        keep(s, JSONObject(call(s.base, "POST", "/Users/AuthenticateWithQuickConnect", null, JSONObject().put("Secret", secret))))
        return true
    }

    private fun keep(s: Server, res: JSONObject) {
        val token = res.optString("AccessToken"); val user = res.optJSONObject("User")
        if (token.isEmpty() || user == null) throw Problem("Jellyfin gave an answer Boldly doesn't know")
        save(Account(s.base, token, user.getString("Id"), user.optString("Name"), s.name))
    }

    // ---- The library -----------------------------------------------------------------

    private val kinds = mapOf("Movie" to "movie", "Series" to "series", "Season" to "season", "Episode" to "episode", "Video" to "video",
        "CollectionFolder" to "library", "UserView" to "library", "Folder" to "folder", "BoxSet" to "folder", "MusicVideo" to "video")

    private val fields = "Overview,ParentId,DateCreated,MediaStreams,Container"

    // One item as the screens and routines see it. Pictures are named, not linked.
    // An episode's own name, without a file name's "Series - s02e01 - " in front.
    fun episodeName(o: JSONObject): String {
        var n = o.optString("Name").trim()
        val series = o.optString("SeriesName").trim()
        if (series.isNotEmpty() && n.startsWith(series, ignoreCase = true)) n = n.substring(series.length).trimStart(' ', '-', '.', '_', '·', ':')
        n = n.replace(Regex("^[sS]\\d{1,2}\\s*[eExX]\\d{1,3}(-?[eE]\\d{1,3})?\\s*[-.:_·]*\\s*"), "")
        return n.ifEmpty { o.optString("Name") }
    }

    fun item(o: JSONObject): JSONObject {
        val id = o.getString("Id"); val type = o.optString("Type")
        val ticks = o.optLong("RunTimeTicks"); val ud = o.optJSONObject("UserData")
        val played = ud?.optBoolean("Played") == true
        val at = if (played) 0 else (ud?.optLong("PlaybackPositionTicks") ?: 0) / TICKS
        val secs = ticks / TICKS
        val out = JSONObject().put("id", id).put("title", if (type == "Episode") episodeName(o) else o.optString("Name")).put("type", kinds[type] ?: "other")
            .put("played", played).put("favourite", ud?.optBoolean("IsFavorite") == true)
            .put("resume", at).put("seconds", secs).put("minutes", secs / 60)
            .put("progress", if (secs > 0 && at > 0) Math.round(at * 100.0 / secs) / 100.0 else 0.0)
            .put("overview", o.optString("Overview"))
        if (secs > 0) out.put("length", length(secs))
        if (at > 0 && secs > at) out.put("left", left(secs - at))
        o.optInt("ProductionYear").takeIf { it > 0 }?.let { out.put("year", it) }
        if (type == "Episode") {
            out.put("series", o.optString("SeriesName")).put("seriesId", o.optString("SeriesId"))
                .put("season", o.optInt("ParentIndexNumber")).put("episode", o.optInt("IndexNumber"))
            out.put("label", "S${o.optInt("ParentIndexNumber")} · E${o.optInt("IndexNumber")}")
            out.put("heading", o.optString("SeriesName"))
        } else {
            out.put("label", when (type) { "Series" -> o.optInt("ProductionYear").takeIf { it > 0 }?.toString() ?: "Series"; else -> o.optInt("ProductionYear").takeIf { it > 0 }?.toString() ?: out.optString("length") })
            out.put("heading", o.optString("Name"))
        }
        // One line under its picture: the episode, then how long is left, else the year or length.
        out.put("line", listOfNotNull(
            if (type == "Episode") "${out.optString("label")} · ${episodeName(o)}" else null,
            out.optString("left").ifEmpty { null } ?: if (type == "Episode") null else out.optString("label").ifEmpty { null },
        ).joinToString(" · "))
        if (o.optString("ParentId").isNotEmpty()) out.put("parent", o.optString("ParentId"))
        o.optJSONObject("ImageTags")?.optString("Primary")?.takeIf { it.isNotEmpty() }?.let { out.put("poster", "jf:$id:Primary:$it") }
        // A wide picture: an episode's own still, else a backdrop, else the series' one.
        val backdrops = o.optJSONArray("BackdropImageTags"); val parentBackdrops = o.optJSONArray("ParentBackdropImageTags")
        val still = when {
            (type == "Episode" || type == "Video") && out.has("poster") -> out.getString("poster")
            backdrops != null && backdrops.length() > 0 -> "jf:$id:Backdrop:${backdrops.getString(0)}"
            parentBackdrops != null && parentBackdrops.length() > 0 && o.optString("ParentBackdropItemId").isNotEmpty() -> "jf:${o.getString("ParentBackdropItemId")}:Backdrop:${parentBackdrops.getString(0)}"
            else -> out.optString("poster")
        }
        if (still.isNotEmpty()) out.put("still", still)
        // Series posters when an episode has none of its own.
        if (!out.has("poster") && o.optString("SeriesPrimaryImageTag").isNotEmpty()) out.put("poster", "jf:${o.optString("SeriesId")}:Primary:${o.optString("SeriesPrimaryImageTag")}")
        return out
    }

    private fun items(a: JSONArray?) = JSONArray((0 until (a?.length() ?: 0)).map { item(a!!.getJSONObject(it)) })

    private fun length(s: Long) = if (s >= 3600) "${s / 3600} h ${(s % 3600) / 60} min" else "${(s / 60).coerceAtLeast(1)} min"
    private fun left(s: Long) = (s / 60).coerceAtLeast(1).let { if (it == 1L) "1 minute left" else if (it < 60) "$it minutes left" else "${it / 60} h ${it % 60} min left" }

    // Carry on watching: what was stopped part way, and the next episode of
    // each series being watched, the last watched first, each series once.
    fun resume(limit: Int): JSONArray {
        val a = need()
        val started = obj("/UserItems/Resume?userId=${a.user}&Limit=$limit&MediaTypes=Video&Fields=Overview,ParentId").optJSONArray("Items")
        val next = obj("/Shows/NextUp?userId=${a.user}&Limit=$limit&EnableResumable=false&Fields=Overview,ParentId").optJSONArray("Items")
        val all = ArrayList<Pair<Long, JSONObject>>()
        fun add(arr: JSONArray?, boost: Long) { for (i in 0 until (arr?.length() ?: 0)) { val o = arr!!.getJSONObject(i)
            val last = o.optJSONObject("UserData")?.optString("LastPlayedDate")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
            all.add((last + boost) to o) } }
        add(started, 0); add(next, 0)
        val seen = HashSet<String>(); val out = JSONArray()
        // Next up has no date of its own: it keeps the order Jellyfin gives (most recent series first) after those that have one.
        all.sortedWith(compareByDescending<Pair<Long, JSONObject>> { it.first }).forEach { (_, o) ->
            val s = o.optString("SeriesId")
            if (s.isNotEmpty() && !seen.add(s)) return@forEach
            if (!seen.add(o.getString("Id"))) return@forEach
            if (out.length() < limit) out.put(item(o))
        }
        return out
    }

    fun latest(limit: Int): JSONArray {
        val a = need()
        return items(JSONArray(get("/Items/Latest?userId=${a.user}&Limit=$limit&IncludeItemTypes=Movie,Episode,Series,Video&Fields=Overview,ParentId,DateCreated")))
    }

    // Films or series by name, a library's or a season's contents, or every episode of a series.
    fun list(type: String, parent: String, series: String, search: String, limit: Int): Pair<JSONArray, Int> {
        val a = need()
        if (series.isNotEmpty()) {
            val o = obj("/Shows/${id(series)}/Episodes?userId=${a.user}&Fields=Overview,ParentId")
            return items(o.optJSONArray("Items")) to o.optInt("TotalRecordCount")
        }
        if (type == "library") { val o = obj("/Users/${a.user}/Views"); return items(o.optJSONArray("Items")) to o.optJSONArray("Items")!!.length() }
        val p = StringBuilder("/Users/${a.user}/Items?Fields=Overview,ParentId&Limit=$limit&EnableTotalRecordCount=true")
        if (parent.isNotEmpty()) p.append("&ParentId=${id(parent)}&SortBy=ParentIndexNumber,IndexNumber,SortName")
        else {
            val kind = mapOf("movie" to "Movie", "series" to "Series", "episode" to "Episode", "video" to "Video")[type.ifEmpty { "movie" }]
                ?: throw Problem("Videos can list films, series, episodes or libraries")
            p.append("&IncludeItemTypes=$kind&Recursive=true&SortBy=SortName")
            if (search.isNotEmpty()) p.append("&SearchTerm=${q(search)}")
        }
        val o = obj(p.toString())
        return items(o.optJSONArray("Items")) to o.optInt("TotalRecordCount")
    }

    private fun id(s: String): String { if (!Regex("^[0-9a-fA-F-]{8,64}$").matches(s)) throw Problem("That isn't a Jellyfin id"); return s }

    private fun episodeOf(series: String): String =
        resume(50).let { r -> (0 until r.length()).map { r.getJSONObject(it) } }.firstOrNull { it.optString("seriesId") == series }?.getString("id")
            ?: list("", "", series, "", 1).first.optJSONObject(0)?.getString("id") ?: throw Problem("That series has no episodes yet")

    // One item in full: the raw answer too, which the player reads.
    fun raw(id: String): JSONObject = obj("/Users/${need().user}/Items/${id(id)}?Fields=$fields")

    fun details(id: String): JSONObject {
        val o = raw(id); val out = item(o)
        val streams = o.optJSONArray("MediaStreams") ?: JSONArray()
        val audio = JSONArray(); val subs = JSONArray()
        for (i in 0 until streams.length()) { val s = streams.getJSONObject(i)
            val t = JSONObject().put("index", s.optInt("Index")).put("title", s.optString("DisplayTitle").ifEmpty { s.optString("Language", "Track") }).put("default", s.optBoolean("IsDefault"))
            when (s.optString("Type")) { "Audio" -> audio.put(t); "Subtitle" -> subs.put(t) } }
        return out.put("audio", audio).put("subtitles", subs).put("plays", plays(o))
    }

    // The next episode after this one, or null.
    fun after(o: JSONObject): JSONObject? {
        val series = o.optString("SeriesId").takeIf { it.isNotEmpty() } ?: return null
        val list = obj("/Shows/${id(series)}/Episodes?userId=${need().user}&StartItemId=${id(o.getString("Id"))}&Limit=2&Fields=Overview,ParentId").optJSONArray("Items")
        return list?.optJSONObject(1)
    }

    fun mark(id: String, played: Boolean?, favourite: Boolean?) {
        val u = need().user
        played?.let { if (it) post("/Users/$u/PlayedItems/${id(id)}") else delete("/Users/$u/PlayedItems/${id(id)}") }
        favourite?.let { if (it) post("/Users/$u/FavoriteItems/${id(id)}") else delete("/Users/$u/FavoriteItems/${id(id)}") }
    }

    // ---- Playing on this phone ------------------------------------------------------------

    // What Android's own player plays from the file as it is; anything else
    // Jellyfin converts (H.264 + AAC over HLS), copying what already fits.
    private val boxes = setOf("mp4", "m4v", "mov", "mkv", "matroska", "webm", "ts", "mpegts")
    private val pictures = setOf("h264", "avc", "hevc", "h265", "vp8", "vp9", "av1")
    private val sounds = setOf("aac", "mp3", "opus", "vorbis", "flac")

    fun plays(o: JSONObject): Boolean {
        if (o.optString("Container").split(',').none { it.trim().lowercase() in boxes }) return false
        val s = o.optJSONArray("MediaStreams") ?: return false
        var video = 0; var audio = ""; var first = ""
        for (i in 0 until s.length()) { val t = s.getJSONObject(i); val codec = t.optString("Codec").lowercase()
            when (t.optString("Type")) {
                "Video" -> { if (codec !in pictures) return false; video++ }
                "Audio" -> { if (first.isEmpty()) first = codec; if (t.optBoolean("IsDefault")) audio = codec }
            } }
        val a = audio.ifEmpty { first }
        return video == 1 && (a.isEmpty() || a in sounds)
    }

    // Where the player reads the video: the file itself, or Jellyfin's converted stream.
    fun stream(o: JSONObject, session: String, keep: Boolean = true): String {
        val id = id(o.getString("Id"))
        // A file Android plays as it is goes through the copy on the phone (Keep), so it plays on offline.
        if (plays(o)) {
            val direct = url("/Videos/$id/stream?static=true&MediaSourceId=$id")
            return if (keep && Keep.of(context).on) Keep.of(context).url(o, direct, headers()) else "$direct&PlaySessionId=$session"
        }
        return url("/Videos/$id/master.m3u8?MediaSourceId=$id&DeviceId=${q(device)}&PlaySessionId=$session" +
            "&VideoCodec=h264&AudioCodec=aac&TranscodingMaxAudioChannels=2&SegmentContainer=ts" +
            "&VideoBitrate=7808000&AudioBitrate=192000&MaxStreamingBitrate=8000000")
    }

    // Where the person is, so Jellyfin shows the same place on every screen.
    fun report(event: String, o: JSONObject, session: String, atMs: Long, paused: Boolean, direct: Boolean) {
        val ticks = atMs * (TICKS / 1000)
        try { send(event, o, session, atMs, paused, direct); later() }
        catch (e: Problem) {
            // No connection: the place is kept and told to Jellyfin once it's back.
            if (event != "start") {
                val total = o.optLong("RunTimeTicks")
                laterPrefs.edit().putString(o.getString("Id"), JSONObject().put("ticks", ticks).put("played", total > 0 && ticks >= total * 9 / 10).toString()).apply()
            }
        }
    }

    private val laterPrefs = context.getSharedPreferences("boldly-media-later", Context.MODE_PRIVATE)

    // Places kept while offline, sent now.
    fun later() {
        val a = account ?: return
        laterPrefs.all.forEach { (id, v) ->
            val o = runCatching { JSONObject(v as String) }.getOrNull() ?: return@forEach
            val body = JSONObject().put("PlaybackPositionTicks", if (o.optBoolean("played")) 0 else o.optLong("ticks")).put("Played", o.optBoolean("played"))
            val ok = runCatching { call(a.url, "POST", "/UserItems/${id(id)}/UserData?userId=${a.user}", a.token, body) }.isSuccess ||
                runCatching { call(a.url, "POST", "/Users/${a.user}/Items/${id(id)}/UserData", a.token, body) }.isSuccess
            if (ok) laterPrefs.edit().remove(id).apply() else return
        }
    }

    private fun send(event: String, o: JSONObject, session: String, atMs: Long, paused: Boolean, direct: Boolean) {
        val path = when (event) { "start" -> "/Sessions/Playing"; "stop" -> "/Sessions/Playing/Stopped"; else -> "/Sessions/Playing/Progress" }
        val id = o.getString("Id")
        val body = JSONObject().put("ItemId", id).put("MediaSourceId", id).put("PlaySessionId", session)
            .put("PositionTicks", atMs * (TICKS / 1000)).put("IsPaused", paused).put("CanSeek", true)
            .put("PlayMethod", if (direct) "DirectPlay" else "Transcode")
        if (event == "progress") body.put("EventName", if (paused) "pause" else "timeupdate")
        post(path, body)
        if (event == "stop" && !direct) runCatching { delete("/Videos/ActiveEncodings?deviceId=${q(device)}&playSessionId=$session") }
    }

    // ---- Capabilities ------------------------------------------------------------------------

    // Errors that aren't Boldly's own sentences never reach the log as they are.
    private fun safe(f: (JSONObject) -> Any?): (JSONObject) -> Any? = { p ->
        try { f(p) } catch (e: Problem) { throw e } catch (e: Exception) { throw Problem("Jellyfin gave an answer Boldly doesn't know") }
    }

    private fun limit(p: JSONObject, d: Int) = p.optInt("limit", d).coerceIn(1, 500)

    val verbs: List<Verb> get() = listOf(
        Verb("media.status", "Jellyfin", "read", "video", "Whether this phone is linked to your Jellyfin, and as whom", noun = "your Jellyfin") {
            // A good moment to send places kept while offline.
            if (linked && laterPrefs.all.isNotEmpty()) Thread { runCatching { later() } }.start()
            JSONObject().put("linked", linked).put("server", account?.server ?: "").put("user", account?.name ?: "").put("trouble", trouble)
        },
        Verb("media.resume", "Carry on watching", "read", "video", "Films stopped part way and the next episode of each series you watch",
            mapOf("limit?" to "int & >0 & <=100 | *12"), noun = "what you were watching", fields = mapOf("media" to field("list", name = "what to carry on"))) { p ->
            JSONObject().put("media", resume(limit(p, 12)))
        }.let(::wrap),
        Verb("media.latest", "New to watch", "read", "video", "What was added to Jellyfin lately",
            mapOf("limit?" to "int & >0 & <=100 | *16"), noun = "what's new", fields = mapOf("media" to field("list", name = "new things"))) { p ->
            JSONObject().put("media", latest(limit(p, 16)))
        }.let(::wrap),
        Verb("media.list", "Films and series", "read", "video", "Films or series by name, a series' episodes, a library or a folder",
            mapOf("type?" to "\"movie\" | \"series\" | \"episode\" | \"video\" | \"library\"", "parent?" to "string", "series?" to "string",
                "search?" to "string", "limit?" to "int & >0 & <=500 | *200"), noun = "your films and series", fields = mapOf("media" to field("list", name = "films and series"))) { p ->
            val (m, total) = list(p.optString("type"), p.optString("parent"), p.optString("series"), p.optString("search"), limit(p, 200))
            JSONObject().put("media", m).put("total", total).put("count", m.length())
        }.let(::wrap),
        Verb("media.get", "About a film", "read", "video", "One film or episode: what it's about, its length, its sound and subtitle tracks",
            mapOf("id" to "string & !=\"\""), noun = "the film") { p -> JSONObject().put("item", details(p.getString("id"))) }.let(::wrap),
        Verb("media.next", "What's next", "read", "video", "The episode after this one, when there is one",
            mapOf("id" to "string"), noun = "what's next", fields = mapOf("media" to field("list", name = "next episode"))) { p ->
            val o = raw(p.getString("id"))
            JSONObject().put("media", JSONArray().apply { after(o)?.let { put(item(it)) } })
        }.let(::wrap),
        Verb("media.play", "Play", "act", "play", "Plays a film or episode full screen on this phone, from where you left off",
            mapOf("id?" to "string", "search?" to "string", "from?" to "\"left\" | \"start\""), noun = "the film",
            would = { p -> "Play " + p.optString("search").ifEmpty { p.optString("title").ifEmpty { "it" } } }) { p ->
            var id = p.optString("id")
            if (id.isEmpty()) {
                val q = p.optString("search").takeIf { it.isNotEmpty() } ?: throw Problem("Say what to play")
                // A name: carry on with it if it's on the carry-on list, else the best match.
                val mine = resume(20).let { r -> (0 until r.length()).map { r.getJSONObject(it) } }.firstOrNull {
                    it.optString("title").contains(q, true) || it.optString("series").contains(q, true) }
                id = mine?.getString("id") ?: run {
                    val found = list("movie", "", "", q, 1).first.optJSONObject(0) ?: list("series", "", "", q, 1).first.optJSONObject(0)
                        ?: throw Problem("Nothing called \"$q\" in your Jellyfin")
                    found.getString("id")
                }
            }
            // A series plays where you are in it: the episode to carry on with, else its first.
            if (raw(id).optString("Type") == "Series") id = episodeOf(id)
            PlayerActivity.play(context, id(id), p.optString("from") == "start")
            JSONObject().put("playing", id)
        }.let(::wrap),
        Verb("media.update", "Mark watched", "act", "video", "Marks a film or episode watched or not, or a favourite",
            mapOf("id" to "string & !=\"\"", "played?" to "bool", "favourite?" to "bool"),
            would = { p -> if (p.has("played")) (if (p.optBoolean("played")) "Mark it watched" else "Mark it not watched") else if (p.optBoolean("favourite")) "Make it a favourite" else "Take it off your favourites" }) { p ->
            mark(p.getString("id"), if (p.has("played")) p.optBoolean("played") else null, if (p.has("favourite")) p.optBoolean("favourite") else null)
            JSONObject()
        }.let(::wrap),
        Verb("media.link", "Link Jellyfin", "act", "link", "Opens the screen to link this phone to your Jellyfin (the address and sign-in stay on the phone)",
            would = { "Link this phone to your Jellyfin" }) {
            context.startActivity(Intent(context, MediaLinkActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            JSONObject()
        },
    )

    private fun wrap(v: Verb) = Verb(v.name, v.title, v.tier, v.glyph, v.summary, v.params, v.risky, v.would, v.fields, v.noun, v.show, safe(v.run))
}

// Pictures named in results ("jf:<id>:Primary:<tag>"), fetched on a few
// threads and kept while there is room.
object Pictures {
    private val cache = object : LruCache<String, Bitmap>(32 * 1024 * 1024) { override fun sizeOf(k: String, b: Bitmap) = b.allocationByteCount }
    private val work = Executors.newFixedThreadPool(4)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    fun cached(ref: String, w: Int) = cache.get("$ref@${bucket(w)}")

    private fun bucket(w: Int) = if (w <= 240) 240 else if (w <= 480) 480 else 960

    fun load(context: Context, ref: String, w: Int, done: (Bitmap?) -> Unit) {
        val key = "$ref@${bucket(w)}"
        cache.get(key)?.let { done(it); return }
        work.execute {
            val b = runCatching { fetch(context, ref, bucket(w)) }.getOrNull()
            if (b != null) cache.put(key, b)
            main.post { done(b) }
        }
    }

    private fun fetch(context: Context, ref: String, w: Int): Bitmap? {
        if (ref.startsWith("https://")) return web(context, ref, w)
        val parts = ref.split(':')
        if (parts.size != 4 || parts[0] != "jf" || !Regex("^[0-9a-fA-F-]{8,64}$").matches(parts[1]) || parts[2] !in setOf("Primary", "Backdrop", "Thumb")) return null
        val file = kept(context, ref, w)
        if (file.exists()) BitmapFactory.decodeFile(file.path)?.let { return it }
        val jf = Jellyfin.of(context)
        if (!jf.linked) return null
        val c = URL(jf.url("/Items/${parts[1]}/Images/${parts[2]}?tag=${URLEncoder.encode(parts[3], "UTF-8")}&maxWidth=$w&quality=85")).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 8000; c.readTimeout = 15000
            jf.headers().forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (c.responseCode != 200) null else c.inputStream.use { it.readBytes() }.let { bytes ->
                runCatching { file.parentFile?.mkdirs(); file.writeBytes(bytes) }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } finally { c.disconnect() }
    }

    // A picture on the web (a story's, from a plugin that may reach its host):
    // https only, redirects only to https, 4 MB at most, cut down to the width
    // it's shown at. A kept copy is used for a day.
    private fun web(context: Context, ref: String, w: Int): Bitmap? {
        val file = kept(context, ref, w)
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < 86_400_000L) BitmapFactory.decodeFile(file.path)?.let { return it }
        var at = URL(ref)
        repeat(4) {
            if (at.protocol != "https") return null
            val c = (at.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000; readTimeout = 15000; instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Boldly")
                setRequestProperty("Accept", "image/webp, image/jpeg, image/png")
            }
            try {
                when (c.responseCode) {
                    200 -> {
                        val out = java.io.ByteArrayOutputStream()
                        c.inputStream.use { s ->
                            val buf = ByteArray(16_384)
                            while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > 4_000_000) return null }
                        }
                        val bytes = out.toByteArray()
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        if (bounds.outWidth <= 0) return null
                        var sample = 1
                        while (bounds.outWidth / (sample * 2) >= w) sample *= 2
                        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
                        runCatching { file.parentFile?.mkdirs(); file.writeBytes(bytes) }
                        return b
                    }
                    301, 302, 303, 307, 308 -> at = URL(at, c.getHeaderField("Location") ?: return null)
                    else -> return null
                }
            } finally { c.disconnect() }
        }
        return null
    }

    // A picture's tag changes when the picture does, so a kept copy never goes stale.
    // It sits in the app's cache, which Android empties when it needs room.
    private fun kept(context: Context, ref: String, w: Int): java.io.File {
        val h = java.security.MessageDigest.getInstance("SHA-1").digest("$ref@$w".toByteArray()).joinToString("") { "%02x".format(it) }
        return java.io.File(context.cacheDir, "boldly-pictures/$h")
    }
}
