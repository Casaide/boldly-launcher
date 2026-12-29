package casa.cassidy.boldly

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

// The videos on this phone, from Android's media store: what the Videos
// screen shows and what video.list / video.play answer. How far each one
// was watched is kept here too, so the list can offer to carry on.
class Video(
    val id: Long, val name: String, val folder: String, val ms: Long, val added: Long,
    val width: Int, val height: Int, val bytes: Long,
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
    val wide get() = width > height
}

class Videos(private val context: Context) {
    private val seen = context.getSharedPreferences("boldly-videos", Context.MODE_PRIVATE)

    val permission: String get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
    fun allowed() = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    // Newest first. Empty when Boldly may not see them yet.
    fun all(): List<Video> {
        if (!allowed()) return emptyList()
        val cols = arrayOf(
            MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.DATE_TAKEN,
            MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.WIDTH, MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.SIZE, MediaStore.Video.Media.ORIENTATION,
        )
        val out = ArrayList<Video>()
        context.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cols, null, null, "${MediaStore.Video.Media.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) {
                val taken = c.getLong(5).takeIf { it > 0 } ?: (c.getLong(6) * 1000)
                // A phone video filmed upright is stored wide and turned on playback.
                val turned = c.getInt(10) % 180 != 0
                val w = c.getInt(7); val h = c.getInt(8)
                out.add(Video(c.getLong(0), title(c.getString(2), c.getString(1)), c.getString(3) ?: "Videos", c.getLong(4), taken,
                    if (turned) h else w, if (turned) w else h, c.getLong(9)))
            }
        }
        return out.sortedByDescending { it.added }
    }

    fun get(id: Long) = all().firstOrNull { it.id == id }

    // A file name made readable: "VID_20261228_181502.mp4" -> "Video, 28 Dec 18:15".
    private fun title(title: String?, file: String?): String {
        val base = (title?.takeIf { it.isNotBlank() } ?: file?.substringBeforeLast('.') ?: "Video").trim()
        Regex("^(?:VID|PXL|video|Screen_Recording|screen-)[_-]?(\\d{4})(\\d{2})(\\d{2})[_-](\\d{2})(\\d{2})").find(base)?.let { m ->
            val (y, mo, d, hh, mm) = m.destructured
            val when_ = runCatching { LocalDate.of(y.toInt(), mo.toInt(), d.toInt()).format(DateTimeFormatter.ofPattern("d MMM")) }.getOrNull() ?: return base
            return (if (base.startsWith("Screen", true)) "Screen recording, " else "Video, ") + "$when_ $hh:$mm"
        }
        return base.replace('_', ' ')
    }

    // ---- Where each one was left -----------------------------------------------

    // Milliseconds watched, or 0 when not started or watched to the end.
    fun left(v: Video): Long = seen.getString(v.id.toString(), null)?.split(',')?.getOrNull(0)?.toLongOrNull() ?: 0
    fun watchedAt(v: Video): Long = seen.getString(v.id.toString(), null)?.split(',')?.getOrNull(1)?.toLongOrNull() ?: 0
    fun done(v: Video) = seen.getString(v.id.toString(), null)?.split(',')?.getOrNull(2) == "done"

    fun keep(v: Video, at: Long, length: Long) {
        val len = if (length > 0) length else v.ms
        val finished = len > 0 && at >= len - 8_000
        val value = if (finished) "0,${System.currentTimeMillis()},done" else if (at > 5_000) "$at,${System.currentTimeMillis()}," else null
        seen.edit().apply { if (value == null && !done(v)) remove(v.id.toString()) else if (value != null) putString(v.id.toString(), value) }.apply()
    }

    // Partly watched, the last one watched first.
    fun carryOn(list: List<Video>): List<Video> = list.filter { left(it) > 0 }.sortedByDescending(::watchedAt)

    // ---- Words -----------------------------------------------------------------

    companion object {
        fun clock(ms: Long): String {
            val s = (ms / 1000).coerceAtLeast(0); val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
        }

        fun minutesLeft(ms: Long): String {
            val m = ((ms + 59_999) / 60_000).coerceAtLeast(1)
            return if (m == 1L) "1 minute left" else if (m < 60) "$m minutes left" else "${m / 60} h ${m % 60} min left"
        }

        private val zone get() = ZoneId.systemDefault()

        // The heading a video sits under: Today, Yesterday, This week, December, 2025.
        fun section(at: Long, today: LocalDate = LocalDate.now()): String {
            val d = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
            return when {
                !d.isBefore(today) -> "Today"
                d == today.minusDays(1) -> "Yesterday"
                d.isAfter(today.minusDays(7)) -> "This week"
                d.year == today.year -> d.format(DateTimeFormatter.ofPattern("MMMM"))
                d.isAfter(today.minusMonths(11).withDayOfMonth(1)) -> d.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                else -> d.year.toString()
            }
        }

        fun day(at: Long): String = Instant.ofEpochMilli(at).atZone(zone).toLocalDate().let { d ->
            d.format(DateTimeFormatter.ofPattern(if (d.year == LocalDate.now().year) "EEE d MMM" else "d MMM yyyy"))
        }
    }

    // ---- Capabilities ----------------------------------------------------------

    fun json(v: Video) = JSONObject().put("id", v.id.toString()).put("name", v.name).put("folder", v.folder)
        .put("length", clock(v.ms)).put("seconds", v.ms / 1000).put("when", day(v.added)).put("wide", v.wide)
        .put("watched", if (done(v)) 1.0 else if (v.ms > 0) (left(v).toDouble() / v.ms).coerceIn(0.0, 1.0).let { Math.round(it * 100) / 100.0 } else 0.0)

    val verbs: List<Verb> get() = listOf(
        Verb("video.list", "Videos", "read", "video", "The videos on this phone, newest first, with their folders",
            mapOf("folder?" to "string", "search?" to "string", "max?" to "int & >0 & <=500 | *50"), noun = "your videos", show = "table") { p ->
            if (!allowed()) throw Problem("Open Videos once and allow Boldly to see your videos")
            val all = all()
            val folder = p.optString("folder"); val q = p.optString("search").lowercase()
            val picked = all.filter { (folder.isEmpty() || it.folder.equals(folder, true)) && (q.isEmpty() || q in it.name.lowercase() || q in it.folder.lowercase()) }
            JSONObject().put("count", picked.size)
                .put("videos", JSONArray(picked.take(p.optInt("max", 50)).map(::json)))
                .put("folders", JSONArray(all.groupBy { it.folder }.entries.sortedByDescending { it.value.size }.map { JSONObject().put("name", it.key).put("count", it.value.size) }))
                .put("carryOn", JSONArray(carryOn(all).take(3).map(::json)))
        },
        Verb("video.play", "Play a video", "act", "video", "Plays a video full screen: by id, by name, or the newest",
            mapOf("id?" to "string", "search?" to "string"), noun = "the video",
            would = { p -> "Play " + (p.optString("search").ifEmpty { p.optString("id").ifEmpty { "the newest video" } }) }) { p ->
            if (!allowed()) throw Problem("Open Videos once and allow Boldly to see your videos")
            val all = all()
            val q = p.optString("search").lowercase()
            val v = p.optString("id").toLongOrNull()?.let { id -> all.firstOrNull { it.id == id } }
                ?: (if (q.isNotEmpty()) all.firstOrNull { q in it.name.lowercase() } ?: all.firstOrNull { q in it.folder.lowercase() } else all.firstOrNull())
                ?: throw Problem(if (q.isNotEmpty()) "No video called \"$q\"" else "There are no videos on this phone")
            PlayerActivity.play(context, v.id)
            JSONObject().put("playing", v.name)
        },
        Verb("video.open", "Open Videos", "act", "video", "Opens the Videos screen, at a folder if you name one",
            mapOf("folder?" to "string"), would = { "Open Videos" }) { p ->
            context.startActivity(Intent(context, VideosActivity::class.java).putExtra("folder", p.optString("folder")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            JSONObject().put("opened", "Videos")
        },
    )
}

// Thumbnails, made off the main thread and kept while there is room.
object Thumbs {
    private val cache = object : LruCache<Long, Bitmap>(24 * 1024 * 1024) { override fun sizeOf(k: Long, b: Bitmap) = b.allocationByteCount }
    private val work = Executors.newFixedThreadPool(3)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    fun cached(id: Long): Bitmap? = cache.get(id)

    fun load(context: Context, v: Video, w: Int, done: (Bitmap?) -> Unit) {
        cache.get(v.id)?.let { done(it); return }
        work.execute {
            val b = runCatching { context.contentResolver.loadThumbnail(v.uri, Size(w, w * 9 / 16), null) }.getOrNull()
            if (b != null) cache.put(v.id, b)
            main.post { done(b) }
        }
    }
}
