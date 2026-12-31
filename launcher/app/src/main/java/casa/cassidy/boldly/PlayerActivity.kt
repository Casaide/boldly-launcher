package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView
import casa.cassidy.boldly.kit.AppView
import org.json.JSONObject
import kotlin.math.abs

// The player: the film and nothing else until you touch it. A tap shows
// back, the name, play/pause and a line to drag; they fade after a few
// seconds. Double tap a side to jump 10 seconds, swipe down to close.
// It carries on where you left off on any screen (Jellyfin keeps the
// place: this player tells it where you are), with "Start over" for a
// moment, and at the end of an episode offers the next one. Wide films
// turn the screen sideways. Files Android plays as they are come straight
// from the server; anything else Jellyfin converts as it goes. Android's
// own VideoView, no libraries.
class PlayerActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val jf by lazy { Jellyfin.of(this) }
    private val reports = java.util.concurrent.Executors.newSingleThreadExecutor()
    private lateinit var strands: IntArray
    private var item: JSONObject? = null
    private var session = ""
    private var direct = false
    private lateinit var view: VideoView
    private lateinit var controls: FrameLayout
    private lateinit var title: TextView
    // The app's player.cue: extra parts around the picture (episodes, next).
    private var parts = JSONObject()
    private lateinit var tools: LinearLayout
    private lateinit var tray: android.widget.HorizontalScrollView
    private lateinit var trayRow: LinearLayout
    private var counting: Runnable? = null
    // The wait, as on the TV page: the picture blurred, its name and a moving
    // line, until a frame really shows. Later waits (buffering, a seek) only dim.
    private lateinit var wait: FrameLayout
    private lateinit var waitArt: ImageView
    private lateinit var waitName: TextView
    private lateinit var waitWords: TextView
    private lateinit var middle: View
    private lateinit var foot: View
    private var begun = false
    private lateinit var playPause: ImageView
    private lateinit var line: Scrub
    private lateinit var now: TextView
    private lateinit var rest: TextView
    private lateinit var big: TextView
    private lateinit var note: TextView
    private lateinit var end: LinearLayout
    private var ready = false
    private var length = 0L
    private var dragging = false
    private var startAt = 0L
    // Where it really is: the place it started from until a frame shows there.
    private val place = Place()
    private var autoplay = true

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        strands = Wash.colours(Folder(this).read(night))
        val id = intent.getStringExtra("id") ?: run { finish(); return }
        parts = runCatching { AppView.part(AppView.dir(this, intent.getStringExtra("app") ?: "videos"), "player")?.let(AppView::read) }.getOrNull() ?: JSONObject()
        // player.cue's offline line: a copy kept as you watch; no line, streaming only.
        parts.optJSONObject("offline").let { o ->
            Keep.of(this).on = o != null && o.optBoolean("keep", true)
            Keep.of(this).mobile = o?.optBoolean("mobile") == true
            Keep.of(this).space = ((o?.optDouble("space", 5.0) ?: 5.0) * 1024 * 1024 * 1024).toLong()
        }
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.setDecorFitsSystemWindows(false)
        window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        window.statusBarColor = 0; window.navigationBarColor = 0
        setContentView(stage())
        immersive()
        registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        open(id, fromStart = intent.getBooleanExtra("start", false))
    }

    // ---- Playing ---------------------------------------------------------------------

    private fun open(id: String, fromStart: Boolean) {
        big.text = ""; big.visibility = View.GONE
        begun = false; waitArt.setImageDrawable(null); waitName.text = ""
        waiting(true, "Starting…")
        show(stay = true)
        Thread {
            // With no connection, a video kept on the phone still plays.
            val r = runCatching { jf.raw(id) }.recoverCatching { e -> Keep.of(this).raw(id) ?: throw e }
            main.post { r.onSuccess { load(it, fromStart) }.onFailure { fail(it.message ?: "This can't play right now") } }
        }.start()
    }

    private fun fail(why: String) {
        ready = false
        waiting(false)
        big.text = why; big.textSize = 18f; big.visibility = View.VISIBLE
        show(stay = true)
    }

    private fun load(o: JSONObject, fromStart: Boolean) {
        stop()
        cancelCount()
        item = o; ready = false
        session = java.util.UUID.randomUUID().toString().replace("-", "")
        direct = jf.plays(o)
        begun = false
        val it = runCatching { jf.item(o) }.getOrNull()
        waitName.text = it?.optString("heading").orEmpty().ifEmpty { o.optString("Name") }
        (it?.optString("still")?.ifEmpty { null } ?: it?.optString("poster")?.ifEmpty { null })?.let { ref ->
            Pictures.load(this, ref, 960) { b -> if (b != null && item === o) waitArt.setImageBitmap(b) }
        }
        waiting(true, if (direct) "Starting…" else "Getting it ready for this phone…")
        length = o.optLong("RunTimeTicks") / (Jellyfin.TICKS / 1000)
        title.text = if (o.optString("Type") == "Episode") "${jf.episodeName(o)} · ${o.optString("SeriesName")} · Season ${o.optInt("ParentIndexNumber")}, episode ${o.optInt("IndexNumber")}" else o.optString("Name")
        end.visibility = View.GONE
        note.visibility = View.GONE
        big.visibility = View.GONE
        val pic = (0 until (o.optJSONArray("MediaStreams")?.length() ?: 0)).map { o.getJSONArray("MediaStreams").getJSONObject(it) }.firstOrNull { it.optString("Type") == "Video" }
        val w = pic?.optInt("Width") ?: 16; val h = pic?.optInt("Height") ?: 9
        requestedOrientation = when {
            w > h * 1.1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            h > w * 1.1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        val ud = o.optJSONObject("UserData")
        startAt = if (fromStart || ud?.optBoolean("Played") == true) 0L else (ud?.optLong("PlaybackPositionTicks") ?: 0) / (Jellyfin.TICKS / 1000)
        autoplay = true
        var first = true
        // Android makes the player again after the app was in the background:
        // it comes back where it was, paused, and says nothing.
        view.setOnPreparedListener { mp ->
            ready = true
            if (mp.duration > 0) length = mp.duration.toLong()
            place.begin(startAt)
            if (startAt > 0) { mp.setOnSeekCompleteListener { place.jumped() }; view.seekTo(startAt.toInt()) }
            if (first) {
                report("start")
                if (startAt > 0) {
                    note.text = "Carrying on from ${clock(startAt)}  ·  Start over"
                    note.visibility = View.VISIBLE
                    main.removeCallbacks(hideNote); main.postDelayed(hideNote, 5000)
                }
            }
            first = false
            if (autoplay) { play(); hideSoon() } else { sync(); show(stay = true) }
        }
        view.setOnCompletionListener { finished() }
        view.setOnInfoListener { _, what, _ ->
            when (what) {
                android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> { begun = true; place.drawn(); waiting(false) }
                android.media.MediaPlayer.MEDIA_INFO_BUFFERING_START -> if (begun) waiting(true, "Loading…")
                android.media.MediaPlayer.MEDIA_INFO_BUFFERING_END -> if (begun) waiting(false)
            }
            false
        }
        // Through the phone's copy first; if that can't play before anything shows, straight from Jellyfin.
        var viaKeep = true
        view.setOnErrorListener { _, _, _ ->
            if (viaKeep && direct && !begun && Keep.of(this).on) {
                viaKeep = false
                runCatching { view.setVideoURI(android.net.Uri.parse(jf.stream(o, session, keep = false)), jf.headers()) }.onFailure { fail("This can't play right now") }
                return@setOnErrorListener true
            }
            val online = getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork != null
            fail(when {
                !online -> "No connection, and this one isn't kept on the phone yet"
                direct -> "This film can't play on this phone"
                else -> "Jellyfin couldn't convert this one"
            }); true }
        runCatching { view.setVideoURI(android.net.Uri.parse(jf.stream(o, session)), jf.headers()) }.onFailure { fail(it.message ?: "This can't play right now") }
        lists(o)
    }

    // ---- Parts from player.cue -------------------------------------------------------

    // A part's answer for the item playing: its read, with "{field}" filled
    // from the item. Null when a field it needs is empty (a film has no series).
    private fun ask(spec: JSONObject, it: JSONObject): org.json.JSONArray? {
        val w = spec.optJSONObject("with") ?: JSONObject()
        val with = JSONObject()
        for (k in w.keys()) {
            val v = w.get(k)
            if (v is String && v.contains("{")) {
                val f = Regex("\\{(\\w+)\\}").replace(v) { m -> it.opt(m.groupValues[1])?.toString().orEmpty() }
                if (f.isEmpty()) return null
                with.put(k, f)
            } else with.put(k, v)
        }
        val r = Engine.of(this).run(spec.optString("read"), with, "player")
        val list = (r.value as? JSONObject)?.optJSONArray(spec.optString("path", "media")) ?: return null
        return list.takeIf { list.length() > 0 }
    }

    private fun named(show: String) = parts.keys().asSequence().mapNotNull { k -> parts.optJSONObject(k)?.takeIf { it.optString("show") == show } }.toList()

    // show: "list" parts: a button at the top that opens a row to pick from.
    private fun lists(o: JSONObject) {
        tools.removeAllViews(); tray.visibility = View.GONE
        val specs = named("list") + named("end"); if (specs.isEmpty()) return
        val it = runCatching { jf.item(o) }.getOrNull() ?: return
        Thread {
            specs.forEach { spec ->
                val got = runCatching { ask(spec, it) }.getOrNull() ?: return@forEach
                main.post {
                    if (item !== o) return@post
                    val b = if (spec.optString("show") == "end") word(spec.optString("label", "Next") + "  ›") { got.optJSONObject(0)?.optString("id")?.let { n -> open(n, fromStart = false) } }
                        else word(spec.optString("label", "More")) { pick(got, it.optString("id")) }
                    tools.addView(b)
                }
            }
        }.start()
    }

    private fun pick(list: org.json.JSONArray, now: String) {
        if (tray.visibility == View.VISIBLE) { tray.visibility = View.GONE; hideSoon(); return }
        trayRow.removeAllViews()
        var here: View? = null
        val w = dp(168f).toInt()
        for (i in 0 until list.length()) {
            val e = list.optJSONObject(i) ?: continue
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val pic = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                    background = GradientDrawable().apply { cornerRadius = dp(12f); setColor(0x33FFFFFF) }
                    outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                }
                addView(pic, LinearLayout.LayoutParams(w, w * 9 / 16))
                val ref = e.optString("still").ifEmpty { e.optString("poster") }
                if (ref.isNotEmpty()) Pictures.load(context, ref, w) { b -> if (b != null) pic.setImageBitmap(b) }
                addView(TextView(context).apply {
                    text = listOf(e.optString("label").takeIf { e.has("episode") }, e.optString("title")).filterNotNull().filter { it.isNotEmpty() }.joinToString(" · ")
                    textSize = 13f; setTextColor(Color.WHITE); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(2f).toInt(), dp(6f).toInt(), 0, 0)
                }, LinearLayout.LayoutParams(w, -2))
                alpha = if (e.optBoolean("played")) 0.6f else 1f
                if (e.optString("id") == now) { alpha = 1f; (getChildAt(0).background as GradientDrawable).setStroke(dp(2f).toInt(), Color.WHITE); here = this }
                setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); tray.visibility = View.GONE; if (e.optString("id") != now) open(e.optString("id"), fromStart = false) }
            }
            trayRow.addView(card, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(12f).toInt() })
        }
        tray.visibility = View.VISIBLE
        show(stay = true)
        here?.let { h -> tray.post { tray.scrollTo((h.left - dp(24f).toInt()).coerceAtLeast(0), 0) } }
    }

    // A plain word button for the bottom row.
    private fun word(label: String, tap: () -> Unit) = TextView(this).apply {
        text = label; textSize = 14f; setTextColor(Color.WHITE); maxLines = 1; isAllCaps = true; letterSpacing = 0.06f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val h = dp(12f).toInt(); setPadding(h, dp(10f).toInt(), h, dp(10f).toInt())
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); tap() }
    }

    private fun waiting(on: Boolean, words: String? = null) {
        if (words != null) waitWords.text = words
        wait.setBackgroundColor(if (begun) 0x5910142A else 0xFF10142A.toInt())
        waitArt.visibility = if (begun) View.GONE else View.VISIBLE
        waitName.visibility = if (begun) View.GONE else View.VISIBLE
        wait.visibility = if (on) View.VISIBLE else View.GONE
        // The time and buttons come once it really plays.
        val first = on && !begun
        middle.visibility = if (first) View.INVISIBLE else View.VISIBLE
        foot.visibility = if (first) View.INVISIBLE else View.VISIBLE
    }

    // A soft light that runs along a thin line, again and again.
    private inner class Flow : View(this@PlayerActivity) {
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2EFFFFFF }
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        private val start = System.currentTimeMillis()
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val r = h / 2
            c.drawRoundRect(0f, 0f, w, h, r, r, track)
            val t = ((System.currentTimeMillis() - start) % 1800) / 1800f
            val e = if (t < .5f) 2 * t * t else 1 - (-2 * t + 2) * (-2 * t + 2) / 2
            val bw = w * .4f; val x = -bw + e * (w + bw)
            glow.shader = LinearGradient(x, 0f, x + bw, 0f, intArrayOf(0x00FFFFFF, Color.WHITE, 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            c.save(); c.clipRect(0f, 0f, w, h); c.drawRoundRect(x, 0f, x + bw, h, r, r, glow); c.restore()
            if (isShown) postInvalidateOnAnimation()
        }
    }

    private fun cancelCount() { counting?.let(main::removeCallbacks); counting = null }

    private fun play() { view.start(); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); end.visibility = View.GONE; sync(); tick(); progress() }

    private fun pause() { if (view.isPlaying) view.pause(); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); keep(); sync() }

    private fun toggle() { if (view.isPlaying) { pause(); show(stay = true) } else { play(); hideSoon() } }

    private fun jump(ms: Int) {
        if (!ready) return
        val to = (place.at(view.currentPosition.toLong()).toInt() + ms).coerceIn(0, length.toInt())
        view.seekTo(to)
        flash(if (ms > 0) "+${ms / 1000}" else "−${-ms / 1000}", if (ms > 0) Gravity.END else Gravity.START)
        sync()
    }

    private fun finished() {
        val o = item ?: return
        // Watched: its copy on the phone goes.
        Keep.of(this).done(o.getString("Id"))
        report("stop", length)
        ready = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sync()
        end.removeAllViews()
        end.addView(pill("Play again", light = false) { cancelCount(); load(o, fromStart = true) })
        end.visibility = View.VISIBLE
        show(stay = true)
        // show: "end" parts (the next episode): offered now, played on their
        // own after the countdown unless something else is tapped.
        val it = runCatching { jf.item(o) }.getOrNull() ?: return
        named("end").forEach { spec ->
            Thread {
                val n = runCatching { ask(spec, it) }.getOrNull()?.optJSONObject(0) ?: return@Thread
                main.post {
                    if (item !== o || counting != null) return@post
                    val what = listOf(n.optString("label").takeIf { n.has("episode") }, n.optString("title")).filterNotNull().filter { it.isNotEmpty() }.joinToString(" · ")
                    val label = spec.optString("label", "Next")
                    val go = { cancelCount(); open(n.getString("id"), fromStart = false) }
                    val b = pill("$label  ·  $what", light = true) { go() }
                    end.addView(b, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(12f).toInt() })
                    var left = spec.optInt("countdown", 0)
                    if (left > 0) {
                        val r = object : Runnable { override fun run() {
                            if (left <= 0) { go(); return }
                            b.text = "$label in $left  ·  $what"; left--; main.postDelayed(this, 1000)
                        } }
                        counting = r; r.run()
                    }
                }
            }.start()
        }
    }

    // ---- Telling Jellyfin where you are ------------------------------------------------

    // Never a place it hasn't reached (see Place).
    private fun report(event: String, at: Long = if (ready) place.at(view.currentPosition.toLong()) else startAt) {
        val o = item ?: return
        val s = session; val paused = !view.isPlaying; val d = direct
        reports.execute { runCatching { jf.report(event, o, s, at, paused, d) } }
    }

    private val every = Runnable { progress() }
    private fun progress() {
        main.removeCallbacks(every)
        if (ready && view.isPlaying) { report("progress"); main.postDelayed(every, 10_000) }
    }

    private fun keep() { if (ready) report("progress") }

    // The last word on what was playing, once: Jellyfin keeps the place (or
    // marks it watched near the end) and stops converting it.
    private fun stop() {
        if (item != null && ready) report("stop")
        main.removeCallbacks(every)
    }

    private fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0); val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    private val ticker = Runnable { tick() }
    private fun tick() {
        main.removeCallbacks(ticker)
        if (ready && !dragging) { val now = place.at(view.currentPosition.toLong()); line.at = if (length > 0) now.toFloat() / length else 0f; times(now) }
        if (view.isPlaying) main.postDelayed(ticker, 250)
    }

    private fun times(at: Long) { now.text = clock(at); rest.text = "−" + clock(length - at) }

    private fun sync() {
        playPause.setImageResource(if (view.isPlaying) R.drawable.g_pause else R.drawable.g_play)
        playPause.contentDescription = if (view.isPlaying) "Pause" else "Play"
        tick()
    }

    // ---- Showing and hiding the controls ------------------------------------------------

    private val hide = Runnable { if (view.isPlaying && !dragging) controls.animate().alpha(0f).setDuration(250).withEndAction { controls.visibility = View.GONE }.start() }
    private val hideNote = Runnable { note.animate().alpha(0f).setDuration(300).withEndAction { note.visibility = View.GONE; note.alpha = 1f }.start() }

    private fun show(stay: Boolean = false) {
        main.removeCallbacks(hide)
        controls.animate().cancel()
        controls.visibility = View.VISIBLE
        controls.animate().alpha(1f).setDuration(150).start()
        if (!stay) hideSoon()
    }

    private fun hideSoon() { main.removeCallbacks(hide); main.postDelayed(hide, 3000) }

    private fun shown() = controls.visibility == View.VISIBLE && controls.alpha > 0.5f

    private fun immersive() {
        window.insetsController?.apply {
            hide(WindowInsets.Type.systemBars())
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has) immersive() }

    // ---- The screen -----------------------------------------------------------------------

    @SuppressLint("ClickableViewAccessibility")
    private fun stage(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        view = VideoView(this)
        // Fills the screen, keeping its shape (VideoView fits within both sides).
        root.addView(view, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))

        big = TextView(this).apply {
            textSize = 40f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; visibility = View.GONE
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); setShadowLayer(dp(12f), 0f, 0f, 0x66000000)
        }
        root.addView(big, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        wait = FrameLayout(this).apply { visibility = View.GONE; isClickable = false }
        waitArt = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0.55f; scaleX = 1.06f; scaleY = 1.06f
            if (android.os.Build.VERSION.SDK_INT >= 31) setRenderEffect(android.graphics.RenderEffect.createBlurEffect(dp(6f), dp(6f), Shader.TileMode.CLAMP))
        }
        wait.addView(waitArt, FrameLayout.LayoutParams(-1, -1))
        val words = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            waitName = TextView(context).apply { textSize = 26f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif", Typeface.BOLD); maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
            waitWords = TextView(context).apply { textSize = 15f; setTextColor(0xD9FFFFFF.toInt()); setPadding(0, dp(6f).toInt(), 0, dp(16f).toInt()) }
            addView(waitName); addView(waitWords)
            addView(Flow(), LinearLayout.LayoutParams(-1, dp(5f).toInt()))
        }
        wait.addView(words, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { val m = dp(32f).toInt(); leftMargin = m; rightMargin = m * 3; bottomMargin = dp(64f).toInt() })
        root.addView(wait, FrameLayout.LayoutParams(-1, -1))

        controls = FrameLayout(this)
        // Soft dark at the top and bottom so the white words read on any picture.
        controls.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x99000000.toInt(), 0)) },
            FrameLayout.LayoutParams(-1, dp(140f).toInt(), Gravity.TOP))
        controls.addView(View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xAA000000.toInt(), 0)) },
            FrameLayout.LayoutParams(-1, dp(170f).toInt(), Gravity.BOTTOM))

        val head = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(round(R.drawable.g_left, 44f, "Back") { finish() })
            title = TextView(context).apply {
                textSize = 17f; setTextColor(Color.WHITE); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); setPadding(dp(12f).toInt(), 0, 0, 0)
            }
            addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        }
        controls.addView(head, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        middle = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(round(R.drawable.g_back10, 52f, "Back 10 seconds") { jump(-10_000); show() })
            playPause = round(R.drawable.g_pause, 76f, "Pause") { toggle() }
            addView(playPause, LinearLayout.LayoutParams(dp(76f).toInt(), dp(76f).toInt()).apply { leftMargin = dp(36f).toInt(); rightMargin = dp(36f).toInt() })
            addView(round(R.drawable.g_ahead10, 52f, "Ahead 10 seconds") { jump(10_000); show() })
        }
        controls.addView(middle, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        val foot = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        this.foot = foot
        end = LinearLayout(this).apply { gravity = Gravity.CENTER; visibility = View.GONE; setPadding(0, 0, 0, dp(14f).toInt()) }
        foot.addView(end, LinearLayout.LayoutParams(-1, -2))
        trayRow = LinearLayout(this)
        tray = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; visibility = View.GONE; addView(trayRow); setPadding(0, 0, 0, dp(12f).toInt()); clipToPadding = false }
        foot.addView(tray, LinearLayout.LayoutParams(-1, -2))
        line = Scrub()
        foot.addView(line, LinearLayout.LayoutParams(-1, dp(36f).toInt()))
        foot.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            now = small(); rest = small().apply { gravity = Gravity.END; setPadding(dp(12f).toInt(), 0, 0, 0) }
            // player.cue's buttons (Episodes, Next episode) sit by the times.
            tools = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL or Gravity.END }
            addView(now, LinearLayout.LayoutParams(-2, -2)); addView(tools, LinearLayout.LayoutParams(0, -2, 1f)); addView(rest, LinearLayout.LayoutParams(-2, -2))
        })
        controls.addView(foot, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        root.addView(controls, FrameLayout.LayoutParams(-1, -1))

        note = TextView(this).apply {
            textSize = 14f; setTextColor(Color.WHITE); visibility = View.GONE
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            val h = dp(16f).toInt(); setPadding(h, dp(10f).toInt(), h, dp(10f).toInt())
            background = GradientDrawable().apply { cornerRadius = dp(22f); setColor(0x33FFFFFF); setStroke(dp(1f).toInt(), 0x33FFFFFF) }
            setOnClickListener { startAt = 0; place.begin(0); place.drawn(); view.seekTo(0); keep(); hideNote.run(); tick() }
        }
        root.addView(note, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply { bottomMargin = dp(110f).toInt() })

        // Words and buttons clear of the notch and the gesture bar, even while hidden.
        root.setOnApplyWindowInsetsListener { _, ins ->
            val s = ins.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val p = dp(16f).toInt()
            head.setPadding(s.left + p, s.top + dp(8f).toInt(), s.right + p, 0)
            foot.setPadding(s.left + dp(24f).toInt(), 0, s.right + dp(24f).toInt(), s.bottom + dp(14f).toInt())
            ins
        }

        val gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            // A tap shows the controls, or hides them again while it plays.
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (shown() && view.isPlaying) { main.removeCallbacks(hide); hide.run() } else show(stay = !view.isPlaying)
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                val third = root.width / 3f
                when {
                    e.x < third -> jump(-10_000)
                    e.x > root.width - third -> jump(10_000)
                    else -> toggle()
                }
                return true
            }
            override fun onFling(a: MotionEvent?, e: MotionEvent, vx: Float, vy: Float): Boolean {
                if (a != null && e.y - a.y > dp(90f) && abs(vy) > abs(vx) * 1.5f) { finish(); return true }
                return false
            }
        })
        val catcher = View(this).apply { setOnTouchListener { _, e -> gestures.onTouchEvent(e) } }
        root.addView(catcher, 2, FrameLayout.LayoutParams(-1, -1))
        return root
    }

    private fun flash(text: String, side: Int) {
        val t = TextView(this).apply {
            this.text = text; textSize = 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x40FFFFFF) }
        }
        val root = window.decorView.findViewById<FrameLayout>(android.R.id.content).getChildAt(0) as FrameLayout
        val s = dp(84f).toInt()
        root.addView(t, FrameLayout.LayoutParams(s, s, Gravity.CENTER_VERTICAL or side).apply { leftMargin = dp(48f).toInt(); rightMargin = dp(48f).toInt() })
        t.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        t.alpha = 0f; t.scaleX = 0.8f; t.scaleY = 0.8f
        t.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(120).withEndAction {
            t.animate().alpha(0f).setStartDelay(350).setDuration(250).withEndAction { root.removeView(t) }.start()
        }.start()
    }

    private fun round(icon: Int, size: Float, label: String, tap: () -> Unit) = ImageView(this).apply {
        setImageResource(icon); imageTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
        val q = (dp(size) * 0.26f).toInt(); setPadding(q, q, q, q); contentDescription = label
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x29FFFFFF) }
        layoutParams = LinearLayout.LayoutParams(dp(size).toInt(), dp(size).toInt())
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); tap() }
    }

    private fun small() = TextView(this).apply {
        textSize = 13f; setTextColor(0xE6FFFFFF.toInt()); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }

    private fun pill(label: String, light: Boolean, tap: () -> Unit) = TextView(this).apply {
        text = label; textSize = 15f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(260f).toInt()
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val h = dp(20f).toInt(); setPadding(h, dp(12f).toInt(), h, dp(12f).toInt())
        setTextColor(if (light) Color.BLACK else Color.WHITE)
        background = GradientDrawable().apply { cornerRadius = dp(24f); setColor(if (light) Color.WHITE else 0x33FFFFFF) }
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); tap() }
    }

    // The line along the bottom: how far in, in the strands colours. Drag
    // anywhere on it to move; the time shows big in the middle meanwhile.
    private inner class Scrub : View(this@PlayerActivity) {
        var at = 0f; set(v) { field = v; invalidate() }
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x4DFFFFFF; strokeCap = Paint.Cap.ROUND }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
        private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; setShadowLayer(dp(4f), 0f, 0f, 0x55000000) }
        private var wasPlaying = false

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { fill.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, strands, null, Shader.TileMode.CLAMP) }

        override fun onDraw(c: Canvas) {
            val y = height / 2f; val r = dp(if (dragging) 9f else 6f); val x0 = r; val x1 = width - r
            val thick = dp(if (dragging) 6f else 4f)
            track.strokeWidth = thick; fill.strokeWidth = thick
            c.drawLine(x0, y, x1, y, track)
            val x = x0 + (x1 - x0) * at.coerceIn(0f, 1f)
            c.drawLine(x0, y, x, y, fill)
            c.drawCircle(x, y, r, knob)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (!ready || length <= 0) return false
            val f = ((e.x - dp(6f)) / (width - dp(12f))).coerceIn(0f, 1f)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent.requestDisallowInterceptTouchEvent(true)
                    dragging = true; wasPlaying = view.isPlaying; if (wasPlaying) view.pause()
                    show(stay = true); big.textSize = 40f
                }
                MotionEvent.ACTION_MOVE -> {}
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    view.seekTo((f * length).toInt())
                    big.visibility = View.GONE
                    if (wasPlaying) play() else sync()
                    hideSoon(); keep(); invalidate(); return true
                }
            }
            at = f
            big.text = clock((f * length).toLong()); big.visibility = View.VISIBLE
            times((f * length).toLong())
            if (e.actionMasked == MotionEvent.ACTION_MOVE) view.seekTo((f * length).toInt())
            return true
        }
    }

    // ---- Life --------------------------------------------------------------------------

    private val noisy = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { pause(); show(stay = true) } }

    override fun onPause() {
        super.onPause()
        if (ready) startAt = place.at(view.currentPosition.toLong())
        autoplay = false
        cancelCount()
        pause(); show(stay = true)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) stop()
        reports.shutdown()
        runCatching { unregisterReceiver(noisy) }; main.removeCallbacksAndMessages(null)
    }

    companion object {
        fun play(context: Context, id: String, fromStart: Boolean = false) = context.startActivity(
            Intent(context, PlayerActivity::class.java).putExtra("id", id).putExtra("start", fromStart).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
