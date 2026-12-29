package casa.cassidy.boldly

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray

// The question before an action runs: what it would do, and who asked.
// Reads: Allow or Not now (allowed reads aren't asked again). Acts: Not
// now, Just this once, or Always. Risky acts (send, pay, delete, install)
// never offer Always. Leaving the card any other way is a no.
class ApproveActivity : Activity() {
    private var answered = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val id = intent.getIntExtra("id", 0)
        val reads = intent.getBooleanExtra("reads", false)
        val always = intent.getBooleanExtra("always", true)
        // A plain yes/no about Boldly itself (save, remove, add to home).
        val question = intent.getStringExtra("question")
        val yes = intent.getStringExtra("yes")
        val lines = runCatching { JSONArray(intent.getStringExtra("lines")) }.getOrDefault(JSONArray()).list().map { it.toString() }
        val cause = when (intent.getStringExtra("cause")) {
            "terminal" -> "Terminal asked"
            "home" -> "From your home screen"
            "widget" -> "From a widget"
            "try" -> "Trying it out"
            else -> "From the hold menu"
        }
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val look = Folder(this).read(night).look
        fun done(a: String) {
            if (answered) return
            answered = true
            Engine.of(this).answer(id, a)
            finish()
        }
        fun text(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
            text = t; textSize = size; setTextColor(color)
            typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        }
        fun button(t: String, filled: Boolean, a: String) = TextView(this).apply {
            text = t; textSize = 15f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (filled) look.paper else look.accent)
            val p = dp(16f).toInt(); setPadding(p, dp(12f).toInt(), p, dp(12f).toInt())
            if (filled) background = GradientDrawable().apply { cornerRadius = dp(24f); setColor(look.accent) }
            setOnClickListener { done(a) }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Wash.panel(this@ApproveActivity, look, Wash.STRANDS, dp(28f))
            elevation = dp(12f)
            val p = dp(22f).toInt(); setPadding(p, p, p, dp(14f).toInt())
            isClickable = true
            addView(text(cause.uppercase(), 11f, look.soft, true).apply { letterSpacing = 0.14f })
            addView(text(question ?: if (reads) "Let Boldly read this?" else "Do this now?", 22f, look.ink, true).apply { setPadding(0, dp(6f).toInt(), 0, dp(8f).toInt()) })
            lines.forEach { addView(text(it, 17f, look.ink).apply { setPadding(0, dp(3f).toInt(), 0, dp(3f).toInt()) }) }
            if (reads) addView(text("You won't be asked again for this.", 13f, look.soft).apply { setPadding(0, dp(8f).toInt(), 0, 0) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(0, dp(16f).toInt(), 0, 0)
                addView(button("Not now", false, "no"))
                if (yes != null) addView(button(yes, true, "once"))
                else if (reads) addView(button("Allow", true, "once"))
                else {
                    if (always) addView(button("Always", false, "always"))
                    addView(button("Just this once", true, "once"))
                }
            })
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(0x66101626)
            setOnClickListener { done("no") }
            addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { val m = dp(12f).toInt(); setMargins(m, m, m, dp(28f).toInt()) })
        })
        box.translationY = dp(40f); box.alpha = 0f
        box.animate().translationY(0f).alpha(1f).setDuration(220).start()
    }

    @Deprecated("Back")
    override fun onBackPressed() { if (!answered) { answered = true; Engine.of(this).answer(intent.getIntExtra("id", 0), "no") }; super.onBackPressed() }

    override fun onDestroy() {
        if (!answered) Engine.of(this).answer(intent.getIntExtra("id", 0), "no")
        super.onDestroy()
    }
}

