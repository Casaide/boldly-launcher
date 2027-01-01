package casa.cassidy.boldly

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

// Whether a newer Boldly is out: one small card above the dock, with one tap
// to get it, as Ekho does. A copy from Play goes by Play's word (Google looks
// at each release first) and Play downloads it behind Boldly, then restarts
// into it. Any other copy looks at Boldly's releases on GitHub, at most twice
// a day, and opens the download (or Obtainium, or the store it came from).
// It only ever offers: nothing is fetched or installed without a tap. Later
// or a swipe puts it away, and nothing more is said for a day.
class Updates(private val act: HomeActivity) {
    private val prefs = act.getSharedPreferences("boldly-updates", Context.MODE_PRIVATE)
    private val build = UpdateRules.release(runCatching { act.packageManager.getPackageInfo(act.packageName, 0).versionName }.getOrNull())
    private val installer = runCatching { act.packageManager.getInstallSourceInfo(act.packageName).installingPackageName }.getOrNull()
    private val source = UpdateRules.source(installer)
    private val io = Executors.newSingleThreadExecutor()
    private var play = PlayState("none", 0, 0)
    private var shown: View? = null
    private var said: Out? = null
    // The card at the bottom, above the dock.
    var bottom = 0

    private val latest get() = prefs.getString("latest", null)?.let { Release(it, prefs.getString("notes", "").orEmpty(), prefs.getLong("at", 0L)) }

    fun resumed() {
        if (build == null) return
        if (source == "play") return PlayUpdate.check(act) { s: PlayState -> act.main.post { play = s; show() } }
        if (System.currentTimeMillis() - prefs.getLong("checked", 0L) < UpdateRules.DAY / 2) return show()
        io.execute { fetch(); act.main.post { show() } }
    }

    // What's out now, put away or not.
    private fun out(): Out? = if (source == "play") UpdateRules.out(play) else build?.let { UpdateRules.out(it, latest, source, System.currentTimeMillis()) }
    private fun key(o: Out) = o.kind + ":" + o.version.ifEmpty { play.code.toString() }

    private fun fetch() = runCatching {
        val c = URL(RELEASES).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        val body = try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
        val r = UpdateRules.newest(JSONArray(body))
        prefs.edit().putLong("checked", System.currentTimeMillis()).apply {
            if (r != null) putString("latest", r.version).putString("notes", r.notes).putLong("at", r.at)
        }.apply()
    }

    fun show() {
        if (!!act.onHome() || act.busy()) return
        val o = out()
        if (o == null || UpdateRules.away(o, key(o), prefs.getString("away", null), prefs.getLong("awayAt", 0L), System.currentTimeMillis())) return close()
        if (o == said && shown != null) return
        draw(o)
    }

    // For the menu's testing chips: the card for the newest release, out or not.
    fun preview() = io.execute {
        fetch()
        act.main.post { latest?.let { draw(Out("out", it.version, it.notes, 0)) } }
    }

    private fun draw(o: Out) {
        val look = act.setup.look
        fun px(v: Float) = act.dp(v).toInt()
        val again = shown != null
        shown?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        said = o
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = act.dp(22f); setColor(look.glass) }
            elevation = act.dp(6f)
            setPadding(px(16f), px(14f), px(10f), px(6f))
        }
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(ImageView(act).apply { setImageDrawable(act.applicationInfo.loadIcon(act.packageManager)) }, LinearLayout.LayoutParams(px(40f), px(40f)).apply { marginEnd = px(12f) })
        val words = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val name = if (o.version.isEmpty()) "A new Boldly" else "Boldly ${o.version}"
        words.addView(TextView(act).apply {
            text = when (o.kind) { "downloading" -> "Getting the new Boldly"; "ready" -> "The new Boldly is ready"; else -> "$name is out" }
            textSize = 16f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        words.addView(TextView(act).apply {
            text = when {
                o.kind == "downloading" -> "${o.percent}% · it carries on while you use your phone"
                o.kind == "ready" -> "Restart Boldly to start using it"
                o.notes.isNotEmpty() -> o.notes
                source == "play" -> "Play gets it while you use your phone"
                else -> "See what's new on the download page"
            }
            textSize = 14f; setTextColor(look.soft); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        })
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(row)
        val buttons = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        buttons.addView(button("Later", look.soft, look) { away(o) })
        when (o.kind) {
            "out" -> buttons.addView(button(if (source == "github") "Get it" else "Update", look.accent, look, strong = true) { get(o) })
            "ready" -> buttons.addView(button("Restart", look.accent, look, strong = true) { close(); PlayUpdate.finish(act) })
        }
        card.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4f) })
        val holder = SwipeAway(act) { away(o) }.apply { addView(card) }
        act.stage.addView(holder, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { leftMargin = px(16f); rightMargin = px(16f); bottomMargin = bottom })
        if (!again) { holder.alpha = 0f; holder.translationY = act.dp(12f); holder.animate().alpha(1f).translationY(0f).setDuration(220).start() }
        shown = holder
    }

    // Where the new one comes from, for this copy.
    private fun get(o: Out) {
        when (source) {
            "play" -> PlayUpdate.start(act)
            "obtainium" -> open(installer?.let { act.packageManager.getLaunchIntentForPackage(it) })
            "store" -> open(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${act.packageName}")))
            else -> open(Intent(Intent.ACTION_VIEW, Uri.parse("$DOWNLOADS/boldly-${o.version}/boldly-${o.version}.apk")))
        }
        // Play's card comes back with how the download goes.
        if (source != "play") close()
    }

    private fun open(i: Intent?) { runCatching { act.startActivity(i!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

    private fun away(o: Out) {
        prefs.edit().putString("away", key(o)).putLong("awayAt", System.currentTimeMillis()).apply()
        close()
    }

    private fun button(label: String, colour: Int, look: Look, strong: Boolean = false, tap: () -> Unit) = TextView(act).apply {
        text = label; textSize = 15f; gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (strong) android.graphics.Color.WHITE else colour)
        val h = act.dp(16f).toInt(); val v = act.dp(9f).toInt()
        setPadding(h, v, h, v); minHeight = act.dp(44f).toInt()
        if (strong) background = GradientDrawable().apply { cornerRadius = act.dp(20f); setColor(look.accent) }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = act.dp(6f).toInt(); topMargin = act.dp(4f).toInt(); bottomMargin = act.dp(8f).toInt() }
        setOnClickListener { tap() }
    }

    fun close() {
        val v = shown ?: return
        shown = null; said = null
        v.animate().alpha(0f).setDuration(160).withEndAction { (v.parent as? android.view.ViewGroup)?.removeView(v) }.start()
    }

    companion object {
        private const val RELEASES = "https://api.github.com/repos/Casaide/boldly-launcher/releases?per_page=20"
        private const val DOWNLOADS = "https://github.com/Casaide/boldly-launcher/releases/download"
    }
}
