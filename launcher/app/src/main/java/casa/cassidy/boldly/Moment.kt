package casa.cassidy.boldly

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Which motion an unlock gets, and playing it. The burst plays once, on the
// first start after install. The first unlock of each morning (4 am to
// noon) gets the gentle rise. Every other unlock gets theme.motion.unlock,
// "none" by default: home is simply there. Any tap skips it.
class Moment(private val context: Context, private val stage: FrameLayout) {
    private val prefs = context.getSharedPreferences("boldly-moment", Context.MODE_PRIVATE)
    private var showing: View? = null

    // Decides and remembers; returns "burst", "gentle" or "none".
    fun next(setup: Setup): String {
        val now = Calendar.getInstance()
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(now.time)
        val morning = now.get(Calendar.HOUR_OF_DAY) in 4 until 12
        if (!prefs.getBoolean("installed", false)) {
            prefs.edit().putBoolean("installed", true).apply { if (morning) putString("morning", day) }.apply()
            return setup.motion("install") ?: "burst"
        }
        if (morning && prefs.getString("morning", null) != day) {
            prefs.edit().putString("morning", day).apply()
            return setup.motion("morning") ?: "gentle"
        }
        return setup.motion("unlock") ?: "none"
    }

    val playing get() = showing != null

    fun play(kind: String, setup: Setup, folder: File) {
        if (kind != "burst" && kind != "gentle") return
        // The morning rise is Boldly's lines; over a person's own picture it
        // would be lines and movement they didn't choose.
        if (kind == "gentle" && !Backgrounds.flows(setup.background)) return
        if (Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) return
        showing?.let { stage.removeView(it) }
        val look = setup.look
        val burst = kind == "burst"
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(picture(if (burst) (if (look.dark) "strands/flight-night" else "strands/warp") else setup.morning, folder)) }
        val words = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (burst) Gravity.CENTER_HORIZONTAL else Gravity.START
            val pad = context.dp(28f).toInt()
            setPadding(pad, 0, pad, 0)
            fun line(t: String, size: Float, colour: Int, face: String, spacing: Float = 0f, top: Float = 0f) = addView(TextView(context).apply {
                text = t; textSize = size; setTextColor(colour); typeface = Typeface.create(face, Typeface.NORMAL); letterSpacing = spacing
                setPadding(0, context.dp(top).toInt(), 0, 0)
            })
            if (burst) {
                line("BOLDLY", 15f, look.accent, "sans-serif-medium", 0.32f)
                line("Welcome aboard", 40f, look.ink, "sans-serif-light", -0.02f, 12f)
                line("Let's set off", 17f, look.soft, "sans-serif", 0f, 8f)
            } else {
                line("Good morning.", 40f, look.ink, "sans-serif-light", -0.02f)
                line(SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date()), 17f, look.soft, "sans-serif", 0f, 8f)
            }
        }
        // A soft paper glow behind the words, so they read over the lines.
        val glow = View(context).apply {
            background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = context.dp(220f)
                colors = intArrayOf(Wash.alpha(look.paper, 0.97f), Wash.alpha(look.paper, 0.97f), Wash.alpha(look.paper, 0f))
            }
        }
        val layer = FrameLayout(context).apply {
            setBackgroundColor(look.paper)
            addView(image, FrameLayout.LayoutParams(-1, -1))
            if (burst) addView(glow, FrameLayout.LayoutParams(-1, context.dp(420f).toInt(), Gravity.CENTER_VERTICAL))
            addView(words, FrameLayout.LayoutParams(-1, -2, if (burst) Gravity.CENTER_VERTICAL else Gravity.TOP).apply { if (!burst) topMargin = (stage.height * 0.2f).toInt() })
            isClickable = true
        }
        stage.addView(layer, FrameLayout.LayoutParams(-1, -1))
        showing = layer
        val out = Runnable { done(layer) }
        layer.setOnClickListener { layer.removeCallbacks(out); done(layer) }
        if (burst) {
            image.scaleX = 2.4f; image.scaleY = 2.4f; image.alpha = 0f
            image.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(1600).setInterpolator(PathInterpolator(0.2f, 0.7f, 0.2f, 1f)).start()
            words.alpha = 0f; words.translationY = context.dp(14f)
            words.animate().alpha(1f).translationY(0f).setStartDelay(840).setDuration(560).start()
            layer.postDelayed(out, 2600)
        } else {
            image.translationY = context.dp(70f); image.alpha = 0f
            image.animate().translationY(0f).alpha(1f).setDuration(2600).setInterpolator(PathInterpolator(0.25f, 0.6f, 0.3f, 1f)).start()
            words.alpha = 0f
            words.animate().alpha(1f).setStartDelay(1040).setDuration(1560).start()
            layer.postDelayed(out, 3200)
        }
    }

    private fun done(layer: View) {
        layer.animate().alpha(0f).setDuration(700).withEndAction { stage.removeView(layer); if (showing === layer) showing = null }.start()
    }

    private fun picture(name: String, folder: File): Bitmap? {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE }
        return Backgrounds.load(context, name, folder, (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES, opts)
    }
}
