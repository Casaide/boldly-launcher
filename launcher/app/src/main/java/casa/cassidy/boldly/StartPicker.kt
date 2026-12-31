package casa.cassidy.boldly

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

// "It starts when…": the sheet Put together opens to make one of yours
// start by itself, and the few questions after (which device, which Wi-Fi,
// what time, which place). Answers come back as the routine's start, an
// optional "Only if" on the event's reading, and a reading to pretend with.
class StartPicker(private val act: HomeActivity, private val ui: AbilityUi) {
    class Picked(val start: JSONObject?, val only: JSONObject? = null, val sample: JSONObject = JSONObject())

    private val look get() = act.setup.look
    private fun px(v: Float) = act.dp(v).toInt()

    // The reading's name in the steps, by event: "device" for Bluetooth.
    fun nameFor(event: String) = when (event.substringBefore('.')) {
        "bluetooth" -> "device"; "wifi" -> "wifi"; "power", "battery" -> "battery"; "screen" -> "unlock"
        "notification" -> "note"; "place" -> "where"; else -> "event"
    }

    fun open(done: (Picked) -> Unit) {
        val rows = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        var group = ""
        fun heading(t: String) = rows.addView(text(t, 11f, look.soft, true).apply { letterSpacing = 0.14f; setPadding(px(4f), px(14f), 0, px(4f)) })
        fun row(glyph: String, colour: Int, title: String, sub: String, run: () -> Unit) = rows.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(54f)
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Wash.alpha(look.ink, 0.1f)), null, GradientDrawable().apply { setColor(-1) })
            addView(ui.icon(glyph, false, 38f, colour))
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(12f), 0, 0, 0)
                addView(text(title, 16f, look.ink, true))
                addView(text(sub, 12f, look.soft))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener { act.ask.close(); run() }
        })
        val blue = 0xFF1F6CC4.toInt()
        heading("TIME AND PLACE")
        row("clock", blue, "At a time", "7:30 on weekdays, or every day") { atTime(done) }
        row("timer", blue, "Every so often", "Every 15 minutes, every hour") { every(done) }
        Events.offered(act).filter { it.group == "TIME AND PLACE" }.forEach { e -> row(e.glyph, 0xFF139A72.toInt(), e.title, e.sub) { event(e, done) } }
        Events.offered(act).filter { it.group != "TIME AND PLACE" }.forEach { e ->
            if (e.group != group) { group = e.group; heading(group) }
            row(e.glyph, colourOf(e), e.title, e.sub) { event(e, done) }
        }
        heading("WHILE AN APP IS OPEN")
        rows.addView(text("Light, movement and magnet start routines inside an app made of files, only while it's on screen.", 13f, look.soft).apply { setPadding(px(4f), 0, px(4f), px(6f)) })
        val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(rows) }
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(text("Pick one. You can also tell your agent: “when the car connects”.", 14f, look.soft).apply { setPadding(0, 0, 0, px(4f)) })
            addView(scroll, LinearLayout.LayoutParams(-1, act.resources.displayMetrics.heightPixels * 55 / 100))
        }
        act.ask.form("It starts when…", box, "Only when I start it") { done(Picked(null)) }
    }

    private fun colourOf(e: Events.Event) = when (e.glyph) {
        "bluetooth" -> 0xFF2F5BD8.toInt(); "wifi" -> 0xFF1E9BD7.toInt(); "battery" -> 0xFFE8742A.toInt(); "bell" -> 0xFFB98200.toInt(); "lock" -> 0xFF5E6B7A.toInt()
        else -> 0xFF139A72.toInt()
    }

    // ---- Questions after the pick -------------------------------------------

    // "10 pm", "22", "7.30", "10:15am" -> "22:00", "22:00", "7:30", "10:15".
    private fun clock(raw: String): String? {
        val m = Regex("^\\s*(\\d{1,2})(?:[:.](\\d{2}))?\\s*([ap])?\\.?\\s*m?\\.?\\s*$", RegexOption.IGNORE_CASE).find(raw) ?: return null
        var h = m.groupValues[1].toInt(); val min = m.groupValues[2].ifEmpty { "00" }.toInt()
        when (m.groupValues[3].lowercase()) { "p" -> if (h < 12) h += 12; "a" -> if (h == 12) h = 0 }
        if (h > 23 || min > 59) return null
        return "$h:${min.toString().padStart(2, '0')}"
    }

    private fun atTime(done: (Picked) -> Unit, typed: String = "7:30") {
        val field = act.ask.field("7:30 or 10 pm", typed).apply { setSelectAllOnFocus(true) }
        val days = listOf("Every day" to "", "Weekdays" to "weekdays", "Weekends" to "weekends")
        var chosen = 0
        val seg = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            days.forEachIndexed { i, (label, _) ->
                addView(text(label, 14f, look.ink, i == 0).apply {
                    gravity = Gravity.CENTER; setPadding(0, px(10f), 0, px(10f))
                    background = GradientDrawable().apply { cornerRadius = act.dp(18f); setColor(if (i == 0) Wash.alpha(look.accent, 0.14f) else 0) }
                    setOnClickListener { chosen = i; (parent as LinearLayout).let { p -> for (k in 0 until p.childCount) (p.getChildAt(k) as TextView).apply { typeface = Typeface.create(if (k == i) "sans-serif-medium" else "sans-serif", Typeface.NORMAL); (background as GradientDrawable).setColor(if (k == i) Wash.alpha(look.accent, 0.14f) else 0) } } }
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; addView(field); addView(seg) }
        act.ask.form("At what time?", box, "Use this time") {
            val typedNow = field.text.toString()
            val t = clock(typedNow)?.takeIf { Syntax.AT.matches(it) }
            if (t == null) { act.notice("Write the time like 7:30 or 10 pm", null); act.main.post { atTime(done, typedNow) }; return@form }
            done(Picked(JSONObject().put("at", t).apply { days[chosen].second.takeIf { it.isNotEmpty() }?.let { put("days", it) } }))
        }
    }

    private fun every(done: (Picked) -> Unit) {
        val opts = listOf("Every 15 minutes" to "15m", "Every 30 minutes" to "30m", "Every hour" to "1h", "Every 3 hours" to "3h", "Once a day" to "1d")
        act.ask.pick("How often?", opts.map { it.first }) { i -> done(Picked(JSONObject().put("every", opts[i].second))) }
    }

    private fun event(e: Events.Event, done: (Picked) -> Unit) {
        val as_ = nameFor(e.id)
        val start = JSONObject().put("when", JSONObject().put("event", e.id).put("as", as_))
        fun only(field: String, value: Any?) = if (value == null) null else JSONObject().put("value", "\$$as_.$field").put("op", "==").put("than", value)
        when (e.id.substringBefore('.')) {
            "bluetooth" -> {
                if (act.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) act.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 31)
                val names = bonded()
                val items = names + "Any device"
                act.ask.pick("Which device?", items, "Devices this phone has paired with.") { i ->
                    val n = names.getOrNull(i)
                    done(Picked(start, only("name", n), JSONObject().put("name", n ?: "Car").put("address", "")))
                }
            }
            "wifi" -> {
                val now = Events.wifiNow()
                val items = listOfNotNull(now.ifEmpty { null }?.let { "$it (you're on it now)" }) + "Any Wi-Fi"
                act.ask.pick("Which Wi-Fi?", items, if (now.isEmpty()) "Android shows Boldly the Wi-Fi's name only with location allowed all the time, so for now it's any Wi-Fi." else "") { i ->
                    val n = if (now.isNotEmpty() && i == 0) now else null
                    done(Picked(start, only("name", n), JSONObject().put("name", n ?: "Home")))
                }
            }
            "screen" -> act.ask.pick("Which unlock?", listOf("The first one each morning", "Every unlock")) { i ->
                done(Picked(start, if (i == 0) only("first", true) else null, JSONObject().put("first", true).put("hour", 7)))
            }
            "place" -> place(e, start, as_, done)
            "notification" -> done(Picked(start, null, JSONObject().put("app", "Signal").put("from", "Sam").put("text", "Are you on your way?").put("group", false)))
            else -> done(Picked(start, null, JSONObject().put("level", 50)))
        }
    }

    @SuppressLint("MissingPermission")
    private fun bonded(): List<String> = runCatching {
        act.getSystemService(BluetoothManager::class.java).adapter.bondedDevices.mapNotNull { it.alias ?: it.name }.distinct().sorted()
    }.getOrDefault(emptyList())

    // Places: pick one, or make one known by the Wi-Fi you're on (or by
    // where you are). Both need location all the time; asked here only.
    private fun place(e: Events.Event, start: JSONObject, as_: String, done: (Picked) -> Unit) {
        if (!Places.allowed(act)) {
            act.ask.confirm("Allow location all the time?",
                "To know when you arrive or leave, Boldly needs Android's location “Allow all the time”. Android hides the Wi-Fi's name otherwise.\n\nYour places stay on this phone. On the next screen, open Location and pick Allow all the time, then come back.",
                "Open settings") { askLocation() }
            return
        }
        val places = Places.list(act)
        act.ask.pick("Which place?", places.map { it.name } + "Add a place") { i ->
            val p = places.getOrNull(i)
            if (p != null) done(Picked(start, JSONObject().put("value", "\$$as_.place").put("op", "==").put("than", p.name), JSONObject().put("place", p.name)))
            else addPlace { name -> done(Picked(start, JSONObject().put("value", "\$$as_.place").put("op", "==").put("than", name), JSONObject().put("place", name))) }
        }
    }

    private fun askLocation() {
        if (act.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            act.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 32); return
        }
        act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${act.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun addPlace(made: (String) -> Unit) {
        val name = act.ask.field("Home, Work…")
        val wifi = Events.wifiNow()
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            addView(name)
            addView(text(if (wifi.isNotEmpty()) "Known by its Wi-Fi, $wifi: the moment you join, no extra battery." else "Known by where you are now, about ${Places.RADIUS.toInt()} m around. It can be a few minutes late.", 14f, look.soft))
        }
        act.ask.form("Add a place", box, if (wifi.isNotEmpty()) "Use this Wi-Fi" else "Use where I am") {
            val n = name.text.toString().trim().ifEmpty { "Home" }
            if (wifi.isNotEmpty()) { Places.save(act, Places.Place(n, listOf(wifi), null, null, Places.RADIUS)); made(n); return@form }
            Thread {
                val here = runCatching { (act.engine.run("location.get", JSONObject(), "places").value as? JSONObject)?.optJSONObject("place") }.getOrNull()
                act.main.post {
                    val lat = here?.optString("latitude")?.toDoubleOrNull() ?: Double.NaN
                    val lon = here?.optString("longitude")?.toDoubleOrNull() ?: Double.NaN
                    if (lat.isNaN() || lon.isNaN()) { act.notice("Couldn't tell where you are just now", null); return@post }
                    Places.save(act, Places.Place(n, emptyList(), lat, lon, Places.RADIUS)); made(n)
                }
            }.start()
        }
    }

    private fun text(t: String, size: Float, colour: Int, medium: Boolean = false) = TextView(act).apply {
        text = t; textSize = size; setTextColor(colour)
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}
