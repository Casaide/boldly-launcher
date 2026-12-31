package casa.cassidy.boldly

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.StatusBarNotification
import java.util.concurrent.CopyOnWriteArrayList

// The phone's notifications for catch-up, through the listener Boldly
// already has (MediaWatch). Read only on the phone, never sent anywhere.
// The actions a notification carries (open, reply, mark read) are kept by
// key and only fire when the person taps, or allows a capability to.
object Inbox {
    class Held(val open: PendingIntent?, val reply: Notification.Action?, val read: Notification.Action?, val actions: List<Notification.Action> = emptyList())

    private val held = HashMap<String, Held>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val changed = Runnable { listeners.forEach { it() } }

    val connected get() = MediaWatch.running != null

    fun listen(f: () -> Unit) { listeners.add(f) }

    // Called by the listener; many posts in a burst become one refresh.
    fun poke() { main.removeCallbacks(changed); main.postDelayed(changed, 300) }

    // Everything showing now that catch-up can use, newest first.
    fun notes(context: Context): List<Note> {
        val w = MediaWatch.running ?: return emptyList()
        val list = runCatching { w.activeNotifications }.getOrNull().orEmpty()
        synchronized(held) {
            held.clear()
            return list.mapNotNull { describe(context, it) }.sortedByDescending { it.postedAt }
        }
    }

    private fun describe(context: Context, sbn: StatusBarNotification): Note? {
        val note = note(context, sbn) ?: return null
        val n = sbn.notification
        val reply = n.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
        val read = n.actions?.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ }
        held[sbn.key] = Held(n.contentIntent, reply, read, n.actions?.toList() ?: emptyList())
        return note
    }

    // ---- the last three days (History.kt), kept as things come in ----

    private val recorder = java.util.concurrent.Executors.newSingleThreadExecutor()
    fun history(context: Context) = History(java.io.File(context.noBackupFilesDir, "catchup-history.json"))

    fun record(context: Context, list: List<StatusBarNotification>) = recorder.execute {
        runCatching {
            val hide = hidden(context)
            val seen = list.mapNotNull { sbn -> note(context, sbn)?.let { History.entry(it, hide) } }
            history(context).add(seen, hide = hide)
            if (remember > 0) memory(context).add(seen, remember, hide = hide)
        }
    }

    // ---- memory (Memory.kt): what's worth keeping longer, when turned on ----

    fun memory(context: Context) = Memory(java.io.File(context.noBackupFilesDir, "memory.json"))
    // How many days memory keeps things (catchup.cue `remember`); 0 is off.
    fun remembers(context: Context): Int { cue(context); return remember }

    // catchup.cue, read again when it changes: `hide` (apps catch-up leaves
    // out) and `names` (the names you go by, so groups that name you come up).
    @Volatile private var cueAt = -1L
    @Volatile private var hide: Set<String> = emptySet()
    @Volatile private var names: List<String> = emptyList()
    @Volatile private var starred: List<String> = emptyList()
    @Volatile private var rules: List<Quiet.Rule> = emptyList()
    @Volatile private var remember = 0
    private fun cue(context: Context) {
        val folder = Folder(context)
        val at = folder.file("catchup").lastModified()
        if (at == cueAt) return
        val j = runCatching { folder.catchup() }.getOrNull()
        fun list(k: String) = j?.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() } }.orEmpty()
        hide = list("hide").toSet(); names = list("names"); starred = list("starred"); rules = Quiet.rules(j); cueAt = at
        // Kept for fewer days, turned off or an app hidden: what's now outside
        // goes at once. A file that can't be read changes nothing here.
        if (j != null) {
            val days = j.optInt("remember", 0).coerceIn(0, Memory.MAX_DAYS)
            remember = days
            val h = hide
            recorder.execute { runCatching { memory(context).tidy(days, hide = h) } }
        }
    }
    fun hidden(context: Context): Set<String> { cue(context); return hide }
    fun names(context: Context): List<String> { cue(context); return names }

    // Quiet times (Quiet.kt): what's shown now, and what's held with when it
    // comes back. `freed`: held things that end by then show anyway.
    class Split(val shown: List<Note>, val held: List<Pair<Note, Long>>)
    fun split(context: Context, list: List<Note>, now: Long = System.currentTimeMillis(), freed: Long = 0L): Split {
        cue(context)
        val held = ArrayList<Pair<Note, Long>>()
        val shown = list.filter { n -> val u = Quiet.until(n, now, rules, starred); if (u != null && u > freed) { held.add(n to u); false } else true }
        return Split(shown, held)
    }

    // A new notification as an event for routines ("A notification comes
    // in"): app, who it's from, its words, whether it's a group and whether
    // it names you. Hidden apps, media and one-time codes never raise it.
    fun announce(context: Context, sbn: StatusBarNotification) = recorder.execute {
        runCatching {
            val n = note(context, sbn) ?: return@runCatching
            if (n.pkg in hidden(context) || Catchup.noise(n) || Catchup.isCode(n)) return@runCatching
            val words = Catchup.lastText(n)
            Events.raise(context, "notification.new", org.json.JSONObject()
                .put("app", n.app).put("from", Catchup.who(n)).put("text", words).put("group", n.group)
                .put("mentionsMe", n.group && Catchup.namesYou(n.title + " " + words, names(context))))
        }
    }

    // A notification as catch-up reads it, with no side effects.
    fun note(context: Context, sbn: StatusBarNotification): Note? {
        if (sbn.packageName == context.packageName || sbn.isOngoing) return null
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        val x = n.extras
        val pm = context.packageManager
        val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrDefault(sbn.packageName)
        val reply = n.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }
        return Note(
            key = sbn.key, pkg = sbn.packageName, app = label, category = n.category ?: "",
            title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "",
            text = x.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: "",
            big = x.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: "",
            lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.map { it.toString() } ?: emptyList(),
            conversation = x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString() ?: "",
            group = x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION),
            messages = messages(x),
            canReply = reply != null,
            choices = reply?.remoteInputs?.flatMap { it.choices?.map(CharSequence::toString) ?: emptyList() } ?: emptyList(),
            postedAt = sbn.postTime,
            important = runCatching {
                val r = android.service.notification.NotificationListenerService.Ranking()
                MediaWatch.running?.currentRanking?.getRanking(sbn.key, r) == true && r.channel?.isImportantConversation == true
            }.getOrDefault(false),
        )
    }

    private fun messages(x: Bundle): List<Message> {
        val list = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 33) x.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle::class.java)
            else @Suppress("DEPRECATION") x.getParcelableArray(Notification.EXTRA_MESSAGES)?.filterIsInstance<Bundle>()?.toTypedArray()
        }.getOrNull() ?: return emptyList()
        return Notification.MessagingStyle.Message.getMessagesFromBundleArray(list).map {
            Message(it.senderPerson?.name?.toString() ?: "", it.text?.toString() ?: "", it.timestamp)
        }
    }

    private fun get(key: String) = synchronized(held) { held[key] } ?: throw Problem("That notification is gone")

    // Opens what the notification opens (its chat, its email).
    fun open(context: Context, key: String) {
        val intent = get(key).open ?: throw Problem("That notification doesn't open anything")
        // Android 14+ asks the sender to allow the start from the background.
        val options = if (android.os.Build.VERSION.SDK_INT >= 34) ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
        intent.send(context, 0, null, null, null, null, options)
    }

    // Sends through the app's own reply action. Only after the person's OK.
    fun reply(context: Context, key: String, text: String) {
        if (text.isBlank()) throw Problem("Nothing to send")
        val action = get(key).reply ?: throw Problem("This one can't be answered from here. Open it instead.")
        val fill = Intent()
        val results = Bundle()
        for (input in action.remoteInputs) results.putCharSequence(input.resultKey, text)
        RemoteInput.addResultsToIntent(action.remoteInputs, fill, results)
        action.actionIntent.send(context, 0, fill)
    }

    // A button the notification itself carries, by its words ("Call back",
    // "Message"). False when it has none, so the caller can open it instead.
    fun press(key: String, words: Regex): Boolean {
        val a = get(key).actions.firstOrNull { it.remoteInputs.isNullOrEmpty() && words.containsMatchIn(it.title?.toString() ?: "") } ?: return false
        a.actionIntent.send()
        return true
    }

    fun markRead(key: String): Boolean {
        val action = get(key).read ?: return false
        runCatching { action.actionIntent.send() }
        return true
    }

    // Gone from the phone for good: Android can't bring a cleared one back.
    fun clear(keys: List<String>) {
        val w = MediaWatch.running ?: throw Problem(NEEDS)
        keys.forEach { runCatching { w.cancelNotification(it) } }
    }

    // Hidden until then, when Android shows it again.
    fun later(keys: List<String>, ms: Long) {
        val w = MediaWatch.running ?: throw Problem(NEEDS)
        keys.forEach { runCatching { w.snoozeNotification(it, ms) } }
    }

    fun settings(context: Context): Intent {
        val c = ComponentName(context, MediaWatch::class.java)
        return Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, c.flattenToString())
            .takeIf { context.packageManager.resolveActivity(it, 0) != null } ?: Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }

    // When catch-up was last looked at: "since 23:10".
    fun seen(context: Context) = context.getSharedPreferences("boldly-catchup", Context.MODE_PRIVATE).getLong("seen", 0L)
    fun saw(context: Context, at: Long = System.currentTimeMillis()) = context.getSharedPreferences("boldly-catchup", Context.MODE_PRIVATE).edit().putLong("seen", at).apply()

    fun digest(context: Context) = Catchup.digest(split(context, notes(context).filter { it.pkg !in hidden(context) }).shown, now = System.currentTimeMillis(), names = names(context))

    // ---- the morning brief and the evening wrap (Brief.kt) ----

    // Calendar events from..before, in order; none without calendar access.
    fun events(context: Context, from: Long, before: Long): List<Event> {
        if (context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) != android.content.pm.PackageManager.PERMISSION_GRANTED) return emptyList()
        val c = android.provider.CalendarContract.Instances.CONTENT_URI.buildUpon().also { android.content.ContentUris.appendId(it, from); android.content.ContentUris.appendId(it, before) }.build()
        val cols = arrayOf(android.provider.CalendarContract.Instances.TITLE, android.provider.CalendarContract.Instances.BEGIN,
            android.provider.CalendarContract.Instances.EVENT_LOCATION, android.provider.CalendarContract.Instances.ALL_DAY)
        return runCatching {
            context.contentResolver.query(c, cols, null, null, android.provider.CalendarContract.Instances.BEGIN + " ASC")?.use { q ->
                buildList { while (q.moveToNext() && size < 20) add(Event(q.getString(0) ?: "Busy", q.getLong(1), q.getString(2)?.trim().orEmpty(), q.getInt(3) == 1)) }
            }
        }.getOrNull().orEmpty()
    }

    // The brief for `kind` ("morning" or "evening") as of now: today's
    // events in the morning, tomorrow's until noon in the evening.
    fun brief(context: Context, kind: String, now: Long = System.currentTimeMillis()): Brief.Said {
        val day = Brief.startOfDay(now)
        val events = if (kind == "morning") events(context, now - 30 * 60_000L, day + 24 * 3600_000L)
            else events(context, day + 24 * 3600_000L, day + 36 * 3600_000L)
        val hide = hidden(context)
        val past = runCatching { history(context).read(now, hide) }.getOrDefault(emptyList())
        val people = if (connected) digest(context).optJSONArray("people") else null
        val waiting = people?.let { a -> (0 until a.length()).map { a.getJSONObject(it).optString("who") } }.orEmpty()
        val held = if (connected) split(context, notes(context).filter { it.pkg !in hide }, now).held.size else 0
        val calendar = context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val sees = android.app.NotificationManager::class.java.let { context.getSystemService(it) }
            .isNotificationListenerAccessGranted(android.content.ComponentName(context, MediaWatch::class.java))
        return Brief.say(kind, now, events, past, waiting, held, sees = sees, calendar = calendar)
    }

    // Which brief is due now, if any; put away once looked at.
    private fun briefs(context: Context) = context.getSharedPreferences("boldly-brief", Context.MODE_PRIVATE)
    fun due(context: Context, now: Long = System.currentTimeMillis()) = Brief.due(now, briefs(context).getStringSet("done", emptySet())!!)
    fun putAway(context: Context, kind: String, now: Long = System.currentTimeMillis()) {
        val keep = briefs(context).getStringSet("done", emptySet())!!.sortedDescending().take(6) + Brief.key(kind, now)
        briefs(context).edit().putStringSet("done", keep.toSet()).apply()
    }

    const val NEEDS = "Boldly needs notification access for catch-up. Allow it in Settings, Notification access."
}
