package casa.cassidy.boldly

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.AlarmClock
import org.json.JSONArray
import org.json.JSONObject

// What the phone itself can do, as Subroutine verbs ("<entity>.<verb>",
// tier read or act, params as CUE constraints), so Boldly's Go engine can
// take these over unchanged later. Each runs on any thread.
class Verb(
    val name: String,
    val title: String,
    val tier: String,
    val glyph: String,
    val summary: String,
    val params: Map<String, String> = emptyMap(),
    // Sending, paying, deleting, installing: asks every time, whatever was allowed.
    val risky: Boolean = false,
    // What it would do, said before it's done: "Turn the torch on".
    val would: (JSONObject) -> String = { title },
    // What its result's fields mean, in the format's #Field shape (kind, yes,
    // no, name, unit), so Put together can offer "If it's on" and say answers.
    val fields: Map<String, JSONObject> = emptyMap(),
    // What the answer is about, said in a sentence: "the torch".
    val noun: String = "",
    // How its answer is best drawn (a Picture kind: readout, plot, table,
    // place, ...); empty means by the answer's shape.
    val show: String = "",
    val run: (JSONObject) -> Any?,
) {
    val reads get() = tier == "read"
    val entity get() = name.substringBefore('.')

    fun json(source: String) = JSONObject().put("name", name).put("title", title).put("kind", "verb").put("tier", tier)
        .put("source", source).put("glyph", glyph).put("summary", summary).put("params", JSONObject(params as Map<*, *>))
        .apply { if (fields.isNotEmpty()) put("fields", JSONObject(fields as Map<*, *>)); if (show.isNotEmpty()) put("show", show) }

    // An answer in words, from its fields: "The torch is off", "Battery 82%".
    fun says(v: Any?): String? {
        val o = v as? JSONObject ?: return null
        val parts = fields.mapNotNull { (k, f) ->
            if (!o.has(k)) return@mapNotNull null
            when (f.optString("kind")) {
                "bool" -> "$noun ${if (o.optBoolean(k)) f.optString("yes") else f.optString("no")}"
                "percent" -> "${f.optString("name", noun)} ${o.optInt(k)}%"
                "number" -> "${f.optString("name", noun)} ${o.opt(k)}${f.optString("unit")}"
                else -> o.optString(k).takeIf { it.isNotEmpty() }
            }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")?.replaceFirstChar { it.uppercase() }
    }
}

fun field(kind: String, yes: String = "", no: String = "", name: String = "", unit: String = ""): JSONObject = JSONObject().put("kind", kind).apply {
    if (yes.isNotEmpty()) put("yes", yes); if (no.isNotEmpty()) put("no", no); if (name.isNotEmpty()) put("name", name); if (unit.isNotEmpty()) put("unit", unit)
}

class Phone(private val context: Context, private val store: AppStore) {
    private val live = Live(context, store)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val camera = context.getSystemService(CameraManager::class.java)
    @Volatile var torchOn = false
        private set
    val torchListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    init {
        runCatching {
            camera.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(id: String, enabled: Boolean) { torchOn = enabled; torchListeners.forEach { it() } }
            }, android.os.Handler(android.os.Looper.getMainLooper()))
        }
    }

    private fun app(p: JSONObject): App = store.resolve(p.optString("app")) ?: throw Problem("${p.optString("app")} isn't on this phone")

    private fun start(i: Intent) {
        val r = context.packageManager.resolveActivity(i, 0) ?: throw Problem("Nothing on this phone does that")
        context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).setPackage(r.activityInfo.packageName))
    }

    val verbs: List<Verb> = listOf(
        Verb("app.list", "Apps", "read", "app", "Every app on the phone") {
            JSONObject().put("apps", JSONArray(store.apps.map { JSONObject().put("id", it.pkg).put("name", it.label) }))
        },
        Verb("app.open", "Open an app", "act", "app", "Opens an app, by package name or role (@camera, @music…)",
            mapOf("app" to "string"), would = { "Open ${store.resolve(it.optString("app"))?.label ?: it.optString("app")}" }) { p ->
            val a = app(p)
            Usage(context).opened(a)
            context.getSystemService(android.content.pm.LauncherApps::class.java).startMainActivity(a.component, a.user, null, null)
            JSONObject().put("opened", a.label)
        },
        Verb("torch.toggle", "Torch on/off", "act", "torch", "Turns the torch on if it's off, off if it's on",
            would = { if (torchOn) "Turn the torch off" else "Turn the torch on" }, fields = TORCH, noun = "the torch") { torch(!torchOn) },
        Verb("torch.get", "Is the torch on?", "read", "torch", "Whether the torch is on", fields = TORCH, noun = "the torch") { JSONObject().put("on", torchOn) },
        Verb("torch.on", "Torch on", "act", "torch", "Turns the torch on", would = { "Turn the torch on" }, fields = TORCH, noun = "the torch") { torch(true) },
        Verb("torch.off", "Torch off", "act", "torch", "Turns the torch off", would = { "Turn the torch off" }, fields = TORCH, noun = "the torch") { torch(false) },
        Verb("torch.set", "Torch", "act", "torch", "Turns the torch on or off", mapOf("on" to "bool"),
            would = { if (it.optBoolean("on", !torchOn)) "Turn the torch on" else "Turn the torch off" }, fields = TORCH, noun = "the torch") { p ->
            torch(if (p.has("on")) p.getBoolean("on") else !torchOn)
        },
        Verb("battery.get", "Battery", "read", "battery", "How full the battery is, whether it's charging, how warm it is",
            fields = mapOf("level" to field("percent", name = "battery"), "charging" to field("bool", "is charging", "isn't charging")), noun = "the battery") {
            val b = context.getSystemService(BatteryManager::class.java)
            val pct = b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val temp = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
            JSONObject().put("level", pct).put("percent", pct).put("charging", b.isCharging).put("temperature", temp / 10.0)
        },
        Verb("timer.start", "Timer", "act", "timer", "Starts a timer in the clock app",
            mapOf("minutes" to "number & >0 & <=1440", "label" to "string | *\"\""),
            would = { "Start a ${minutes(it.optDouble("minutes", 0.0))} timer" }) { p ->
            val secs = (p.optDouble("minutes", 0.0) * 60).toInt().takeIf { it > 0 } ?: throw Problem("How many minutes?")
            start(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, secs).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .apply { p.optString("label").takeIf { it.isNotEmpty() }?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) } })
            JSONObject().put("seconds", secs)
        },
        Verb("alarm.set", "Alarm", "act", "alarm", "Sets an alarm in the clock app",
            mapOf("hour" to "int & >=0 & <=23", "minute" to "int & >=0 & <=59 | *0", "label" to "string | *\"\""),
            would = { "Set an alarm for %d:%02d".format(it.optInt("hour"), it.optInt("minute")) }) { p ->
            if (!p.has("hour")) throw Problem("What time?")
            start(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, p.getInt("hour")).putExtra(AlarmClock.EXTRA_MINUTES, p.optInt("minute"))
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true).apply { p.optString("label").takeIf { it.isNotEmpty() }?.let { putExtra(AlarmClock.EXTRA_MESSAGE, it) } })
            JSONObject().put("hour", p.getInt("hour")).put("minute", p.optInt("minute"))
        },
        Verb("media.now", "What's playing", "read", "play", "The song playing now, or the last one",
            fields = mapOf("playing" to field("bool", "is playing", "isn't playing"), "title" to field("text")), noun = "music") {
            live.read(listOf("music")).getJSONObject("music").apply { remove("apps") }
        },
        Verb("media.toggle", "Play or pause", "act", "play", "Plays or pauses the music", would = { "Play or pause the music" }) { live.media("toggle"); JSONObject() },
        Verb("media.next", "Next song", "act", "play", "Skips to the next song", would = { "Skip to the next song" }) { live.media("next"); JSONObject() },
        Verb("volume.get", "Volume", "read", "volume", "How loud media plays, 0 to 100", fields = mapOf("level" to field("percent", name = "volume")), noun = "the volume") {
            JSONObject().put("level", 100 * audio.getStreamVolume(AudioManager.STREAM_MUSIC) / audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        },
        Verb("volume.set", "Set volume", "act", "volume", "Sets how loud media plays, 0 to 100", mapOf("level" to "int & >=0 & <=100"),
            would = { "Set the volume to ${it.optInt("level")}%" }) { p ->
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (p.optInt("level").coerceIn(0, 100) * max + 50) / 100, AudioManager.FLAG_SHOW_UI)
            JSONObject().put("level", p.optInt("level"))
        },
        Verb("notification.list", "Notifications", "read", "bell", "The notifications on the phone now (needs notification access)") {
            val w = MediaWatch.running ?: throw Problem("Boldly needs notification access for this. Allow it in Settings, Notification access.")
            val list = w.activeNotifications.orEmpty().filter { !it.isOngoing }.map { n ->
                val x = n.notification.extras
                JSONObject().put("id", n.key).put("app", store.find(n.packageName)?.label ?: n.packageName)
                    .put("title", x.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() ?: "")
                    .put("text", x.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString() ?: "")
                    .put("at", n.postTime)
            }
            JSONObject().put("notifications", JSONArray(list))
        },
        // ---- catch-up (Catchup.kt sorts, Inbox.kt acts) ----
        Verb("catchup.list", "Catch up", "read", "bell", "What's waiting for you: people first (with missed calls), then what can wait",
            fields = mapOf("says" to field("text")), noun = "catch-up") {
            if (!Inbox.connected) throw Problem(Inbox.NEEDS)
            Inbox.digest(context)
        },
        Verb("catchup.brief", "Brief", "read", "bell", "The morning brief or the evening wrap: first event, who wrote overnight, what's still waiting",
            mapOf("kind" to "*\"morning\" | \"evening\""), fields = mapOf("says" to field("text")), noun = "brief") { p ->
            val b = Inbox.brief(context, p.optString("kind", "morning").ifEmpty { "morning" })
            JSONObject().put("kind", b.kind).put("says", b.hello + " " + b.says)
                .put("rows", JSONArray(b.rows.map { JSONObject().put("when", it.mark).put("what", it.what).put("sub", it.sub) }))
        },
        Verb("notification.open", "Open a notification", "act", "bell", "Opens what a notification opens (its chat, its email)",
            mapOf("key" to "string"), would = { "Open that notification" }) { p -> Inbox.notes(context); Inbox.open(context, p.optString("key")); JSONObject().put("opened", true) },
        Verb("notification.reply", "Reply", "act", "bell", "Answers a message through its app's own reply. Asks you every time",
            mapOf("key" to "string", "text" to "string & =~\"^.{1,2000}$\""), risky = true,
            would = { "Send \"${it.optString("text")}\"" }) { p ->
            Inbox.notes(context); Inbox.reply(context, p.optString("key"), p.optString("text")); JSONObject().put("sent", true)
        },
        Verb("notification.clear", "Clear", "act", "bell", "Clears notifications from the phone (they don't come back)",
            mapOf("keys" to "[...string]"), would = { "Clear ${keys(it).size} notification${if (keys(it).size == 1) "" else "s"}" }) { p ->
            val k = keys(p); Inbox.clear(k); JSONObject().put("cleared", k.size)
        },
        Verb("notification.later", "Later", "act", "bell", "Hides notifications until later, when the phone shows them again",
            mapOf("keys" to "[...string]", "minutes" to "int & >=1 & <=10080"),
            would = { "Hide ${keys(it).size} for ${minutes(it.optInt("minutes").toDouble())}s" }) { p ->
            val k = keys(p); Inbox.later(k, p.optInt("minutes") * 60_000L); JSONObject().put("later", k.size)
        },
        Verb("notification.read", "Mark read", "act", "bell", "Marks a message read in its app, where the app allows it",
            mapOf("key" to "string"), would = { "Mark it read" }) { p -> Inbox.notes(context); JSONObject().put("read", Inbox.markRead(p.optString("key"))) },
    )

    private fun torch(on: Boolean): JSONObject {
        val id = camera.cameraIdList.firstOrNull { camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            ?: throw Problem("This phone has no torch")
        camera.setTorchMode(id, on)
        torchOn = on
        return JSONObject().put("on", on)
    }

    private fun keys(p: JSONObject): List<String> = p.optJSONArray("keys")?.let { a -> (0 until a.length()).map { a.optString(it) } }
        ?: listOfNotNull(p.optString("key").takeIf { it.isNotEmpty() })

    private val TORCH get() = mapOf("on" to field("bool", "is on", "is off"))

    private fun minutes(m: Double) = if (m >= 60 && m % 60 == 0.0) "${(m / 60).toInt()} hour" else if (m == m.toInt().toDouble()) "${m.toInt()} minute" else "$m minute"
}

// Something the person should read, not a crash.
class Problem(message: String) : Exception(message)
