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
import kotlin.math.abs

// The player: the video and nothing else until you touch it. A tap shows
// back, the name, play/pause and a line to drag; they fade after a few
// seconds. Double tap a side to jump 10 seconds, swipe down to close.
// It carries on where you left off (with "Start over" for a moment), and
// at the end offers the next video from the same list. Wide videos turn
// the screen sideways. Android's own VideoView, no libraries.
class PlayerActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var videos: Videos
    private lateinit var strands: IntArray
    private lateinit var video: Video
    private var queue: List<Video> = emptyList()
    private lateinit var view: VideoView
    private lateinit var controls: FrameLayout
    private lateinit var title: TextView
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
    private var autoplay = true

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        videos = Videos(this)
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        strands = Wash.colours(Folder(this).read(night))
        val id = intent.getLongExtra("id", -1)
        val folder = intent.getStringExtra("folder").orEmpty()
        val all = videos.all()
        video = all.firstOrNull { it.id == id } ?: run { finish(); return }
        queue = if (folder.isEmpty()) all else all.filter { it.folder == folder }
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.setDecorFitsSystemWindows(false)
        window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        window.statusBarColor = 0; window.navigationBarColor = 0
        setContentView(stage())
        immersive()
        registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        load(video, resume = true)
    }

    // ---- Playing ---------------------------------------------------------------------

    private fun load(v: Video, resume: Boolean) {
        video = v; ready = false; length = v.ms
        title.text = v.name
        end.visibility = View.GONE
        note.visibility = View.GONE
        requestedOrientation = when {
            v.width > v.height * 1.1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            v.height > v.width * 1.1 -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        startAt = if (resume) videos.left(v) else 0L
        autoplay = true
        var first = true
        // Android makes the player again after the app was in the background:
        // it comes back where it was, paused, and says nothing.
        view.setOnPreparedListener { mp ->
            ready = true
            if (mp.duration > 0) length = mp.duration.toLong()
            if (startAt > 0) view.seekTo(startAt.toInt())
            if (first && startAt > 0) {
                note.text = "Carrying on from ${Videos.clock(startAt)}  ·  Start over"
                note.visibility = View.VISIBLE
                main.removeCallbacks(hideNote); main.postDelayed(hideNote, 5000)
            }
            first = false
            if (autoplay) { play(); hideSoon() } else { sync(); show(stay = true) }
        }
        view.setOnCompletionListener { finished() }
        view.setOnErrorListener { _, _, _ ->
            ready = false
            big.text = "This video can't play here"; big.textSize = 18f; big.visibility = View.VISIBLE
            show(); true
        }
        view.setVideoURI(v.uri)
    }

    private fun play() { view.start(); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); end.visibility = View.GONE; sync(); tick() }

    private fun pause() { if (view.isPlaying) view.pause(); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); keep(); sync() }

    private fun toggle() { if (view.isPlaying) { pause(); show(stay = true) } else { play(); hideSoon() } }

    private fun jump(ms: Int) {
        if (!ready) return
        val to = (view.currentPosition + ms).coerceIn(0, length.toInt())
        view.seekTo(to)
        flash(if (ms > 0) "+${ms / 1000}" else "−${-ms / 1000}", if (ms > 0) Gravity.END else Gravity.START)
        sync()
    }

    private fun finished() {
        videos.keep(video, length, length)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sync()
        end.removeAllViews()
        end.addView(pill("Play again", light = false) { load(video, resume = false) })
        next()?.let { n -> end.addView(pill("Next  ·  ${n.name}", light = true) { load(n, resume = true) }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(12f).toInt() }) }
        end.visibility = View.VISIBLE
        show(stay = true)
    }

    // The one after it in the list it was opened from (older), else none.
    private fun next(): Video? = queue.indexOfFirst { it.id == video.id }.takeIf { it >= 0 }?.let { queue.getOrNull(it + 1) }

    private fun keep() { if (ready) videos.keep(video, view.currentPosition.toLong(), length) }

    private val ticker = Runnable { tick() }
    private fun tick() {
        main.removeCallbacks(ticker)
        if (ready && !dragging) { line.at = if (length > 0) view.currentPosition.toFloat() / length else 0f; times(view.currentPosition.toLong()) }
        if (view.isPlaying) main.postDelayed(ticker, 250)
    }

    private fun times(at: Long) { now.text = Videos.clock(at); rest.text = "−" + Videos.clock(length - at) }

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
        root.addView(view, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        big = TextView(this).apply {
            textSize = 40f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; visibility = View.GONE
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); setShadowLayer(dp(12f), 0f, 0f, 0x66000000)
        }
        root.addView(big, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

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

        val middle = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(round(R.drawable.g_back10, 52f, "Back 10 seconds") { jump(-10_000); show() })
            playPause = round(R.drawable.g_pause, 76f, "Pause") { toggle() }
            addView(playPause, LinearLayout.LayoutParams(dp(76f).toInt(), dp(76f).toInt()).apply { leftMargin = dp(36f).toInt(); rightMargin = dp(36f).toInt() })
            addView(round(R.drawable.g_ahead10, 52f, "Ahead 10 seconds") { jump(10_000); show() })
        }
        controls.addView(middle, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        val foot = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        end = LinearLayout(this).apply { gravity = Gravity.CENTER; visibility = View.GONE; setPadding(0, 0, 0, dp(14f).toInt()) }
        foot.addView(end, LinearLayout.LayoutParams(-1, -2))
        line = Scrub()
        foot.addView(line, LinearLayout.LayoutParams(-1, dp(36f).toInt()))
        foot.addView(LinearLayout(this).apply {
            now = small(); rest = small().apply { gravity = Gravity.END }
            addView(now, LinearLayout.LayoutParams(0, -2, 1f)); addView(rest, LinearLayout.LayoutParams(0, -2, 1f))
        })
        controls.addView(foot, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        root.addView(controls, FrameLayout.LayoutParams(-1, -1))

        note = TextView(this).apply {
            textSize = 14f; setTextColor(Color.WHITE); visibility = View.GONE
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            val h = dp(16f).toInt(); setPadding(h, dp(10f).toInt(), h, dp(10f).toInt())
            background = GradientDrawable().apply { cornerRadius = dp(22f); setColor(0x33FFFFFF); setStroke(dp(1f).toInt(), 0x33FFFFFF) }
            setOnClickListener { startAt = 0; view.seekTo(0); videos.keep(video, 0, length); hideNote.run(); tick() }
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
            big.text = Videos.clock((f * length).toLong()); big.visibility = View.VISIBLE
            times((f * length).toLong())
            if (e.actionMasked == MotionEvent.ACTION_MOVE) view.seekTo((f * length).toInt())
            return true
        }
    }

    // ---- Life --------------------------------------------------------------------------

    private val noisy = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { pause(); show(stay = true) } }

    override fun onPause() {
        super.onPause()
        if (ready) startAt = view.currentPosition.toLong()
        autoplay = false
        pause(); show(stay = true)
    }

    override fun onDestroy() { super.onDestroy(); runCatching { unregisterReceiver(noisy) }; main.removeCallbacksAndMessages(null) }

    companion object {
        fun play(context: Context, id: Long, folder: String = "") = context.startActivity(
            Intent(context, PlayerActivity::class.java).putExtra("id", id).putExtra("folder", folder).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
