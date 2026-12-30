package casa.cassidy.boldly

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// Remember: ask what someone said, and see the original message. The answers
// sit low, just above the question, within reach of a thumb. Off until the
// person turns it on here; turning it off forgets everything it kept.
class MemoryActivity : Activity() {
    companion object { const val WORDS = "words" }

    private val main = Handler(Looper.getMainLooper())
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()
    private lateinit var look: Look
    private lateinit var body: LinearLayout
    private lateinit var answers: LinearLayout
    private lateinit var scroll: ScrollView
    private var question: EditText? = null
    private var asked = 0
    private val typed = Runnable { ask(question?.text?.toString().orEmpty()) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = 0; window.navigationBarColor = 0
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val setup = Folder(this).read(night)
        look = setup.look
        val strands = Wash.colours(setup)
        val stage = FrameLayout(this)
        stage.post {
            val art = runCatching { assets.open("${setup.background}.jpg").use(BitmapFactory::decodeStream) }.getOrNull()
            stage.background = BitmapDrawable(resources, Wash.sheet(this, stage.width.coerceAtLeast(1), stage.height.coerceAtLeast(1), look, strands, art))
        }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM }
        scroll = ScrollView(this).apply { addView(body, FrameLayout.LayoutParams(-1, -1)); isFillViewport = true }
        stage.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        stage.setOnApplyWindowInsetsListener { _, ins ->
            val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime())
            val p = dp(20f).toInt(); scroll.setPadding(p, bars.top + dp(8f).toInt(), p, bars.bottom + dp(16f).toInt()); ins
        }
        setContentView(stage)
        start()
    }

    override fun onDestroy() { super.onDestroy(); io.shutdownNow() }

    private fun start() {
        body.removeAllViews()
        if (Inbox.remembers(this) <= 0) off() else on(intent.getStringExtra(WORDS).orEmpty())
    }

    // ---- Off: say what it does, plainly, before anything is kept ----------------

    private fun off() {
        head("Remember what people said")
        body.addView(words("Ask \"what did the plumber say about the boiler?\" months later and see their message.", 16f, look.ink), lp(10))
        body.addView(words("Boldly keeps only messages that hold a price, a day or time, a promise, a phone number or an address. " +
            "They stay on this phone, in Boldly's own storage, for a year. Codes, newsletters and apps you hide from catch-up are never kept. " +
            "Nothing is sent anywhere. Turn it off here and everything kept is forgotten.", 14f, look.soft), lp(10))
        if (!Inbox.connected) body.addView(words("Boldly also needs notification access, the same as catch-up.", 14f, look.soft), lp(10))
        body.addView(row(
            button("Turn on") {
                io.execute {
                    val problem = Remember.keep(this, Remember.DEFAULT_DAYS)
                    main.post {
                        if (problem != null) body.addView(words("Couldn't turn it on: $problem", 14f, look.soft), lp(10))
                        else if (!Inbox.connected) runCatching { startActivity(Inbox.settings(this)) }.also { start() }
                        else start()
                    }
                }
            },
            button("Not now", filled = false) { finish() }), lp(20))
    }

    // ---- On: answers above, the question at the bottom ------------------------------

    private fun on(start: String) {
        val days = Inbox.remembers(this)
        head("Remember")
        answers = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(answers, lp(6))
        val q = EditText(this).apply {
            hint = "What did… say about…?"; setText(start); textSize = 17f; setTextColor(look.ink); setHintTextColor(look.soft)
            setSingleLine(); imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(18f).toInt(), dp(14f).toInt(), dp(18f).toInt(), dp(14f).toInt())
            background = GradientDrawable().apply { cornerRadius = dp(24f); setColor(look.card); setStroke(dp(1f).toInt(), Wash.alpha(look.ink, 0.12f)) }
            setOnEditorActionListener { _, _, _ -> ask(text.toString()); true }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { main.removeCallbacks(typed); main.postDelayed(typed, 180) }
            })
        }
        question = q
        body.addView(q, lp(14))
        body.addView(LinearLayout(this).apply {
            addView(words("Keeps $days days · on this phone only", 12f, look.soft), LinearLayout.LayoutParams(0, -2, 1f))
            addView(words("Turn off", 12f, look.accent).apply { setPadding(dp(12f).toInt(), dp(8f).toInt(), 0, dp(8f).toInt()); setOnClickListener { turnOff() } })
        }, lp(6))
        ask(start)
    }

    private fun ask(text: String) {
        val n = ++asked
        io.execute {
            val now = System.currentTimeMillis()
            val all = runCatching { Inbox.memory(this).read(now, Inbox.remembers(this), Inbox.hidden(this)) }.getOrDefault(emptyList())
            val found = if (text.isBlank()) all.take(12) else Memory.find(all, text)
            main.post { if (n == asked) show(text, all.size, found, now) }
        }
    }

    private fun show(text: String, total: Int, found: List<Kept>, now: Long) {
        answers.removeAllViews()
        when {
            total == 0 -> answers.addView(words("Nothing kept yet. Messages that mention a price, a time or a promise will show here as they come in.", 15f, look.soft), lp(4))
            found.isEmpty() -> answers.addView(words("Nothing kept about that.", 15f, look.soft), lp(4))
            else -> {
                if (text.isBlank()) answers.addView(words("Kept lately", 13f, look.soft), lp(4))
                // Best answer nearest the thumb: the list reads upwards.
                found.asReversed().forEach { answers.addView(card(it, now), lp(10)) }
            }
        }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN); question?.requestFocus() }
    }

    private fun card(k: Kept, now: Long): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val p = dp(16f).toInt(); setPadding(p, dp(14f).toInt(), p, dp(12f).toInt())
        background = GradientDrawable().apply { cornerRadius = dp(20f); setColor(look.glass) }
        addView(LinearLayout(context).apply {
            addView(words(k.who, 15f, look.ink).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(words("${k.app} · ${Remember.day(k.at, now)}", 12f, look.soft))
        })
        if (k.facts.isNotEmpty()) addView(words(k.facts.joinToString("  ·  ") { it.said }, 13f, look.accent), lp(4))
        addView(words(k.text, 15f, look.ink).apply { setTextIsSelectable(true) }, lp(6))
        addView(LinearLayout(context).apply {
            gravity = Gravity.END
            packageManager.getLaunchIntentForPackage(k.pkg)?.let { open ->
                addView(link("Open ${k.app}") { runCatching { startActivity(open) } })
            }
            addView(link("Forget") { io.execute { Inbox.memory(this@MemoryActivity).forget(k.id); main.post { ask(question?.text?.toString().orEmpty()) } } })
        }, lp(6))
    }

    private fun turnOff() {
        val sheet = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sheet.addView(words("Turn off and forget everything kept?", 16f, look.ink))
        sheet.addView(row(button("Turn off") {
            io.execute { val problem = Remember.keep(this, 0); main.post { if (problem == null) start() else sheet.addView(words("Couldn't: $problem", 14f, look.soft)) } }
        }, button("Keep it", filled = false) { body.removeView(sheet) }), lp(12))
        body.addView(sheet, lp(16))
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    // ---- Parts -------------------------------------------------------------------------

    private fun head(title: String) {
        body.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply { text = "‹"; textSize = 30f; setTextColor(look.ink); setPadding(0, 0, dp(14f).toInt(), dp(4f).toInt()); contentDescription = "Back"; setOnClickListener { finish() } })
            addView(TextView(context).apply { text = title; textSize = 28f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) })
        })
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top.toFloat()).toInt() }

    private fun words(t: String, size: Float, colour: Int) = TextView(this).apply { text = t; textSize = size; setTextColor(colour) }

    private fun link(label: String, tap: () -> Unit) = words(label, 13f, look.accent).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(14f).toInt(), dp(8f).toInt(), 0, dp(4f).toInt()); setOnClickListener { tap() }
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        views.forEachIndexed { i, v -> addView(v, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = dp(10f).toInt() }) }
    }

    private fun button(label: String, filled: Boolean = true, tap: () -> Unit) = TextView(this).apply {
        text = label; textSize = 15f; gravity = Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val h = dp(20f).toInt(); setPadding(h, dp(12f).toInt(), h, dp(12f).toInt())
        setTextColor(if (filled) look.paper else look.accent)
        background = GradientDrawable().apply { cornerRadius = dp(24f); setColor(if (filled) look.accent else Wash.alpha(look.accent, 0.12f)) }
        setOnClickListener { tap() }
    }
}
