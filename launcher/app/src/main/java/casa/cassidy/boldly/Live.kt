package casa.cassidy.boldly

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.provider.CalendarContract
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Lets Boldly see what's playing (media sessions need a notification
// listener) and, for catch-up, what's waiting. Notifications are read on the
// phone only (Inbox.kt), never sent anywhere.
class MediaWatch : NotificationListenerService() {
    override fun onListenerConnected() { running = this; Inbox.poke(); runCatching { Inbox.record(this, activeNotifications.orEmpty().toList()) } }
    override fun onListenerDisconnected() { if (running === this) running = null; Inbox.poke() }
    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) { Inbox.poke(); if (sbn != null) { Inbox.record(this, listOf(sbn)); Inbox.announce(this, sbn) } }
    override fun onNotificationRemoved(sbn: android.service.notification.StatusBarNotification?) = Inbox.poke()

    companion object {
        @Volatile var running: MediaWatch? = null
    }
}

// The phone values widgets read: time, battery, calendar, music. Each is a
// small JSON object at "/<name>/…". Values that need a permission say so in
// "needs", and the widget offers to grant it instead of showing nothing.
class Live(private val context: Context, private val store: AppStore) {
    private val prefs = context.getSharedPreferences("boldly-live", Context.MODE_PRIVATE)
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    val listener = ComponentName(context, MediaWatch::class.java)

    fun canSeeMusic(): Boolean = runCatching { sessions.getActiveSessions(listener); true }.getOrDefault(false)
    fun canSeeCalendar() = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    // Catch-up in a few values: says ("Maria wrote."), empty, count, and the
    // first three people (who, last, app) for a widget to list.
    private fun catchup(): JSONObject {
        val d = Inbox.digest(context)
        val people = d.getJSONArray("people")
        val top = JSONArray()
        for (i in 0 until minOf(3, people.length())) people.getJSONObject(i).let { p ->
            top.put(JSONObject().put("who", p.optString("who")).put("app", p.optString("app"))
                .put("last", p.optString("last").ifEmpty { p.optJSONObject("calls")?.let { c -> "Missed call" + if (c.optInt("count") > 1) "s (${c.optInt("count")})" else "" } ?: "" }))
        }
        return JSONObject().put("says", d.optString("says")).put("count", people.length()).put("empty", people.length() == 0)
            .put("people", top).put("access", Inbox.connected)
    }

    fun read(names: List<String>): JSONObject {
        val o = JSONObject()
        val needs = JSONArray()
        for (n in names) when (n) {
            "time" -> o.put("time", time())
            "battery" -> o.put("battery", battery())
            "calendar" -> { if (!canSeeCalendar()) needs.put("calendar"); o.put("calendar", calendar()) }
            "music" -> { if (!canSeeMusic()) needs.put("music"); o.put("music", music()) }
            "catchup" -> { if (!Inbox.connected) needs.put("catchup"); o.put("catchup", catchup()) }
        }
        o.put("needs", needs)
        return o
    }

    private fun time(): JSONObject {
        val now = Date()
        return JSONObject()
            .put("hm", SimpleDateFormat("HH:mm", Locale.getDefault()).format(now))
            .put("day", SimpleDateFormat("EEEE", Locale.getDefault()).format(now))
            .put("date", SimpleDateFormat("d MMMM", Locale.getDefault()).format(now))
    }

    private fun battery(): JSONObject {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val pc = if (level < 0) 0 else level * 100 / scale
        return JSONObject().put("percent", pc).put("level", pc / 100.0).put("charging", charging)
            .put("text", "$pc%" + if (charging) ", charging" else "")
            .put("says", if (charging) "Battery, charging" else "Battery")
    }

    private fun calendar(): JSONObject {
        val events = JSONArray()
        if (canSeeCalendar()) runCatching {
            val now = System.currentTimeMillis()
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
                android.content.ContentUris.appendId(it, now); android.content.ContentUris.appendId(it, now + 24 * 3600_000L)
            }.build()
            context.contentResolver.query(uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION),
                null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
                val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
                while (c.moveToNext() && events.length() < 12) {
                    val begin = c.getLong(1)
                    val whenText = if (c.getInt(2) == 1) "All day" else if (begin <= now) "Now" else fmt.format(Date(begin))
                    events.put(JSONObject().put("title", c.getString(0) ?: "Busy").put("when", whenText).put("where", c.getString(3)?.trim().orEmpty()))
                }
            }
        }
        val soon = JSONArray().apply { for (i in 0 until minOf(2, events.length())) put(events.get(i)) }
        // Without access it isn't "nothing on": empty stays false and the widget offers access.
        return JSONObject().put("events", events).put("soon", soon).put("next", if (events.length() > 0) events.get(0) else JSONObject())
            .put("empty", events.length() == 0 && canSeeCalendar()).put("access", canSeeCalendar())
    }

    // What's playing; when nothing is, what played last, so the widget can
    // offer to resume it, and the music apps to start one.
    private fun music(): JSONObject {
        val c = controller()
        val meta = c?.metadata
        val playing = c?.playbackState?.state == PlaybackState.STATE_PLAYING || (c == null && audio.isMusicActive)
        if (meta != null) prefs.edit()
            .putString("title", meta.getString(MediaMetadata.METADATA_KEY_TITLE))
            .putString("artist", meta.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST))
            .putString("app", c.packageName).apply()
        val lastTitle = prefs.getString("title", null)
        val lastApp = prefs.getString("app", null)
        val apps = JSONArray()
        val musicApps = context.packageManager.queryIntentActivities(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC), 0)
            .map { it.activityInfo.packageName } + listOfNotNull(lastApp)
        musicApps.distinct().mapNotNull { store.find(it) }.take(4).forEach { apps.put(JSONObject().put("app", it.pkg)) }
        return JSONObject()
            .put("playing", playing)
            .put("none", meta == null && !playing)
            .put("title", meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: lastTitle ?: "")
            .put("artist", meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: prefs.getString("artist", "") ?: "")
            .put("app", c?.packageName ?: lastApp ?: "")
            .put("toggle", if (playing) "Pause" else "Play")
            .put("last", lastTitle != null)
            .put("fresh", lastTitle == null && meta == null)
            .put("apps", apps)
    }

    private fun controller(): MediaController? = runCatching { sessions.getActiveSessions(listener) }.getOrNull()?.let { list ->
        list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
    }

    // toggle, play, next, previous. With no session in reach, the media key
    // goes to whichever app played last, which resumes it.
    fun media(what: String) {
        val c = controller()
        if (c != null) {
            val t = c.transportControls
            when (what) {
                "next" -> t.skipToNext()
                "previous" -> t.skipToPrevious()
                "play" -> t.play()
                else -> if (c.playbackState?.state == PlaybackState.STATE_PLAYING) t.pause() else t.play()
            }
            return
        }
        val code = when (what) {
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            else -> if (audio.isMusicActive) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY
        }
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    fun onChange(run: () -> Unit) = runCatching {
        sessions.addOnActiveSessionsChangedListener({ run() }, listener)
    }
}
