package casa.cassidy.boldly

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

// Boldly's own bottom sheet, in place of Android's stock dialogs: the
// theme's card colour, our type, rounded fields, a main button that is
// visibly off until there's something to do. It rides above the keyboard.
class AskSheet(private val act: HomeActivity) {
    private val look get() = act.setup.look
    private var shown: View? = null
    private fun px(v: Float) = act.dp(v).toInt()

    val showing get() = shown != null

    // A question with a text box: examples fill it in, `send` gets the words.
    fun ask(title: String, note: String, hint: String, examples: List<String>, button: String, start: String = "", send: (String) -> Unit) {
        val strands = Wash.colours(act.setup)
        val field = EditText(act).apply {
            setText(start); this.hint = hint; textSize = 17f; setTextColor(look.ink); setHintTextColor(look.soft)
            minLines = 3; maxLines = 6; gravity = Gravity.TOP or Gravity.START
            setPadding(px(16f), px(14f), px(16f), px(14f))
            background = GradientDrawable().apply { cornerRadius = act.dp(20f); setColor(Wash.alpha(look.ink, if (look.dark) 0.10f else 0.05f)); setStroke(px(1f), Wash.alpha(look.ink, 0.12f)) }
        }
        val go = text(button, 17f, 0xFFFFFFFF.toInt(), true).apply {
            gravity = Gravity.CENTER; setPadding(0, px(15f), 0, px(15f))
            background = GradientDrawable(GradientDrawable.Orientation.BL_TR, strands).apply { cornerRadius = act.dp(26f) }
        }
        fun ready() { go.alpha = if (field.text.isBlank()) 0.4f else 1f }
        field.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = ready()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        ready()
        go.setOnClickListener {
            val words = field.text.toString().trim()
            if (words.isEmpty()) { field.error = "Say what you want first"; field.requestFocus(); return@setOnClickListener }
            close(); send(words)
        }
        val chips = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        examples.forEach { e ->
            chips.addView(text(e, 14f, look.accent, true).apply {
                setPadding(px(14f), px(9f), px(14f), px(9f))
                background = GradientDrawable().apply { cornerRadius = act.dp(18f); setColor(Wash.alpha(look.accent, 0.12f)) }
                layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = px(8f) }
                setOnClickListener { field.setText(e); field.setSelection(e.length) }
            })
        }
        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(22f), px(20f), px(22f), px(18f))
            background = GradientDrawable().apply { cornerRadii = floatArrayOf(act.dp(28f), act.dp(28f), act.dp(28f), act.dp(28f), 0f, 0f, 0f, 0f); setColor(look.card) }
            elevation = act.dp(16f); isClickable = true
            addView(text(title, 22f, look.ink, true))
            if (note.isNotEmpty()) addView(text(note, 14f, look.soft).apply { setPadding(0, px(4f), 0, px(14f)) })
            addView(field, LinearLayout.LayoutParams(-1, -2))
            if (examples.isNotEmpty()) addView(HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12f) })
            addView(go, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(16f) })
            addView(text("Cancel", 15f, look.soft, true).apply { gravity = Gravity.CENTER; setPadding(0, px(12f), 0, px(4f)); setOnClickListener { close() } }, LinearLayout.LayoutParams(-1, -2))
        }
        onCancel = {}
        show(card)
        field.requestFocus()
        field.postDelayed({ act.getSystemService(InputMethodManager::class.java).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }, 150)
    }

    // A list to pick one from (rows in our type, scrolls when long).
    fun pick(title: String, items: List<String>, note: String = "", cancelled: () -> Unit = {}, picked: (Int) -> Unit) {
        val rows = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        items.forEachIndexed { i, t ->
            rows.addView(text(t, 17f, look.ink).apply {
                setPadding(px(4f), px(13f), px(4f), px(13f))
                background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Wash.alpha(look.ink, 0.1f)), null, GradientDrawable().apply { setColor(-1) })
                setOnClickListener { close(); picked(i) }
            })
        }
        val scroll = android.widget.ScrollView(act).apply { isVerticalScrollBarEnabled = false; addView(rows) }
        val card = base(title, note)
        card.addView(scroll, LinearLayout.LayoutParams(-1, minOf(act.resources.displayMetrics.heightPixels * 6 / 10, px(56f) * items.size + px(8f))))
        card.addView(cancel { cancelled() })
        onCancel = cancelled
        show(card)
    }

    // Yes or no, with an optional third way.
    fun confirm(title: String, note: String, yes: String, other: Pair<String, () -> Unit>? = null, no: String = "Not now", done: () -> Unit) {
        val card = base(title, note)
        card.addView(main(yes) { close(); done() })
        other?.let { (t, f) -> card.addView(text(t, 16f, look.accent, true).apply { gravity = Gravity.CENTER; setPadding(0, px(14f), 0, px(2f)); setOnClickListener { close(); f() } }, LinearLayout.LayoutParams(-1, -2)) }
        card.addView(cancel(no) {})
        onCancel = {}
        show(card)
    }

    // Any content (a small form) with one main button.
    fun form(title: String, content: View, button: String, done: () -> Unit) {
        val card = base(title, "")
        card.addView(content, LinearLayout.LayoutParams(-1, -2))
        card.addView(main(button) { close(); done() })
        card.addView(cancel {})
        onCancel = {}
        show(card)
    }

    // A rounded text field in our style, for forms.
    fun field(hint: String, start: String = "") = EditText(act).apply {
        setText(start); this.hint = hint; textSize = 17f; setTextColor(look.ink); setHintTextColor(look.soft)
        setPadding(px(16f), px(14f), px(16f), px(14f))
        background = GradientDrawable().apply { cornerRadius = act.dp(20f); setColor(Wash.alpha(look.ink, if (look.dark) 0.10f else 0.05f)); setStroke(px(1f), Wash.alpha(look.ink, 0.12f)) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(10f) }
    }

    private var onCancel: () -> Unit = {}

    private fun base(title: String, note: String) = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(22f), px(20f), px(22f), px(18f))
        background = GradientDrawable().apply { cornerRadii = floatArrayOf(act.dp(28f), act.dp(28f), act.dp(28f), act.dp(28f), 0f, 0f, 0f, 0f); setColor(look.card) }
        elevation = act.dp(16f); isClickable = true
        addView(text(title, 22f, look.ink, true).apply { setPadding(0, 0, 0, px(if (note.isEmpty()) 10f else 4f)) })
        if (note.isNotEmpty()) addView(text(note, 15f, look.soft).apply { setPadding(0, 0, 0, px(14f)); setLineSpacing(0f, 1.15f) })
    }

    private fun main(t: String, run: () -> Unit) = text(t, 17f, 0xFFFFFFFF.toInt(), true).apply {
        gravity = Gravity.CENTER; setPadding(0, px(15f), 0, px(15f))
        background = GradientDrawable(GradientDrawable.Orientation.BL_TR, Wash.colours(act.setup)).apply { cornerRadius = act.dp(26f) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14f) }
        setOnClickListener { run() }
    }

    private fun cancel(t: String = "Cancel", run: () -> Unit) = text(t, 15f, look.soft, true).apply {
        gravity = Gravity.CENTER; setPadding(0, px(12f), 0, px(4f))
        layoutParams = LinearLayout.LayoutParams(-1, -2)
        setOnClickListener { close(); run() }
    }

    private fun show(card: View) {
        close(now = true)
        val root = FrameLayout(act).apply {
            setBackgroundColor(0x55101626); isClickable = true
            setOnClickListener { close(); onCancel(); onCancel = {} }
            addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            // Above the keyboard and the gesture bar.
            setOnApplyWindowInsetsListener { _, insets ->
                val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
                val bars = insets.getInsets(WindowInsets.Type.systemBars()).bottom
                card.translationY = -maxOf(ime, 0).toFloat()
                card.setPadding(card.paddingLeft, card.paddingTop, card.paddingRight, px(18f) + if (ime > 0) 0 else bars)
                insets
            }
        }
        act.stage.addView(root, FrameLayout.LayoutParams(-1, -1))
        root.requestApplyInsets()
        card.translationY = act.dp(40f); root.alpha = 0f
        root.animate().alpha(1f).setDuration(180).start()
        card.animate().translationY(0f).setDuration(220).start()
        shown = root
    }

    fun close(now: Boolean = false) {
        val v = shown ?: return
        shown = null
        act.currentFocus?.let { act.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0) }
        if (now) act.stage.removeView(v) else v.animate().alpha(0f).setDuration(150).withEndAction { act.stage.removeView(v) }.start()
    }

    private fun text(t: String, size: Float, colour: Int, medium: Boolean = false) = TextView(act).apply {
        text = t; textSize = size; setTextColor(colour)
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}
