package casa.cassidy.boldly.codes

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import casa.cassidy.boldly.Folder
import casa.cassidy.boldly.Look
import casa.cassidy.boldly.Problem
import casa.cassidy.boldly.Wash
import casa.cassidy.boldly.dp

// One code on screen. Three ways in:
//   SHOW <id>        a saved code, big and bright for a till or a gate
//   TEXT + FORMAT    just scanned: name it and save it
//   PICK, or a shared or opened picture: read the code on it, then the same
// Never says Saved before it is, and never saves without a code and a name.
class CodeActivity : Activity() {
    companion object {
        const val SHOW = "show"
        const val TEXT = "text"
        const val FORMAT = "format"
        const val COLOUR = "colour"
        const val PICK = "pick"
        private const val PICKED = 7
        // Full brightness only for two minutes: a code left open in a pocket
        // must not keep the screen at full brightness until the battery runs out.
        private const val BRIGHT_MS = 120_000L
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var look: Look
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private val codes by lazy { Codes.of(this) }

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
        // What matters sits low, within reach of a thumb.
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM }
        scroll = ScrollView(this).apply { addView(body, FrameLayout.LayoutParams(-1, -1)); isFillViewport = true }
        stage.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        stage.setOnApplyWindowInsetsListener { _, ins ->
            val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime())
            val p = dp(20f).toInt(); scroll.setPadding(p, bars.top + dp(8f).toInt(), p, bars.bottom + dp(24f).toInt()); ins
        }
        setContentView(stage)
        start(intent)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); start(i) }

    private fun start(i: Intent) {
        val shared = picture(i)
        when {
            i.hasExtra(SHOW) -> codes.all().firstOrNull { it.id == i.getStringExtra(SHOW) }?.let(::show) ?: nothing("That code is gone")
            i.hasExtra(TEXT) -> name(i.getStringExtra(TEXT).orEmpty(), i.getStringExtra(FORMAT).orEmpty(), i.getStringExtra(COLOUR).orEmpty())
            shared != null -> fromPicture(shared)
            i.getBooleanExtra(PICK, false) -> pick()
            else -> finish()
        }
    }

    private fun picture(i: Intent): Uri? = when (i.action) {
        Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
        Intent.ACTION_VIEW -> i.data
        else -> null
    }

    private fun pick() {
        runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICKED) }
            .onFailure { nothing("Nothing on this phone can pick a picture") }
    }

    @Deprecated("Activity result")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(request, result, data)
        if (request != PICKED) return
        val uri = data?.data
        if (result != RESULT_OK || uri == null) finish() else fromPicture(uri)
    }

    private fun fromPicture(uri: Uri) {
        head("Reading the picture…", "")
        Thread {
            val r = runCatching { Read.picture(this, uri) }
            main.post {
                val p = r.getOrNull()
                val f = p?.found
                if (f != null) name(f.text, f.format, p.colour)
                else {
                    head("No code on that picture", if (r.isFailure) "Boldly couldn't open it." else "Try a sharper screenshot, or scan it with the camera.")
                    body.addView(row(button("Scan with the camera") { startActivity(Intent(this, ScanActivity::class.java)); finish() },
                        button("Pick another", filled = false) { pick() }), lp(18))
                }
            }
        }.start()
    }

    // ---- Name it -----------------------------------------------------------------------

    private fun name(text: String, format: String, colour: String) {
        if (text.isEmpty()) return nothing("There was no code on that")
        val what = What.of(text)
        val same = codes.all().firstOrNull { it.text == text && it.format == format }
        head(if (same != null) "Already saved" else "Save this code", if (same != null) "As ${same.name}. Give it a new name or keep it." else "${Art.kind(format)} · ${what.line}")
        body.addView(codeCard(text, format), lp(16))
        val field = EditText(this).apply {
            hint = "What is it? (World Coffee card)"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            textSize = 17f; setTextColor(look.ink); setHintTextColor(look.soft); isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_DONE
            val h = dp(16f).toInt(); setPadding(h, dp(14f).toInt(), h, dp(14f).toInt())
            background = GradientDrawable().apply { cornerRadius = dp(18f); setColor(look.glass); setStroke(dp(1f).toInt(), Wash.alpha(look.ink, 0.10f)) }
            same?.let { setText(it.name); setSelection(it.name.length) }
        }
        body.addView(field, lp(16))
        val note = words("", 14f, look.soft)
        val save = button("Save") {}
        val go = {
            val n = Names.tidy(field.text.toString())
            if (n.isEmpty()) note.text = "Give it a name first"
            else runCatching { codes.save(text, format, n, colour) }
                .onSuccess { c -> hideKeys(field); show(c, saved = true) }
                .onFailure { note.text = (it as? Problem)?.message ?: "Not saved" }
        }
        save.setOnClickListener { go() }
        field.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_DONE) { go(); true } else false }
        body.addView(row(save, button("Not now", filled = false) { finish() }), lp(14))
        body.addView(note, lp(8))
        if (same == null) { field.requestFocus(); window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE) }
    }

    // ---- Show it -----------------------------------------------------------------------

    private fun show(c: Codes.Code, saved: Boolean = false) {
        codes.shown(c.id)
        bright(true)
        val what = What.of(c.text)
        head(c.name, if (saved) "Saved. It's in Codes, and \"show ${c.name}\" brings it back." else "${Art.kind(c.format)} · ${what.line}")
        body.addView(codeCard(c.text, c.format), lp(16))
        // Under a barcode, its number, for a till that can't read it.
        if (!Art.square(c.format)) body.addView(words(c.text, 18f, look.ink).apply { gravity = Gravity.CENTER; letterSpacing = 0.12f }, lp(10))
        val acts = ArrayList<View>()
        what.link?.takeIf { what.kind == "link" }?.let { url -> acts += button("Open link") { open(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
        what.wifi?.let { w -> acts += button("Join ${w.ssid.ifEmpty { "Wi-Fi" }}") { join(w) } }
        if (what.kind == "text" || what.kind == "number") acts += button("Copy", filled = acts.isEmpty()) { copy(c.text) }
        if (acts.isNotEmpty()) body.addView(row(*acts.toTypedArray()), lp(16))
        val rename = button("Rename", filled = false) { renaming(c) }
        val delete = button("Delete", filled = false) {}
        var armed = false
        delete.setOnClickListener {
            if (!armed) { armed = true; delete.text = "Tap again to delete"; main.postDelayed({ armed = false; delete.text = "Delete" }, 4000) }
            else runCatching { codes.remove(c.id) }.onSuccess { finish() }
        }
        body.addView(row(rename, delete, button("Done", filled = false) { finish() }), lp(14))
    }

    private fun renaming(c: Codes.Code) {
        head("Rename", c.name)
        val field = EditText(this).apply {
            setText(c.name); setSelection(c.name.length); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            textSize = 17f; setTextColor(look.ink); isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_DONE
            val h = dp(16f).toInt(); setPadding(h, dp(14f).toInt(), h, dp(14f).toInt())
            background = GradientDrawable().apply { cornerRadius = dp(18f); setColor(look.glass) }
        }
        val note = words("", 14f, look.soft)
        val go = { runCatching { codes.rename(c.id, field.text.toString()) }.onSuccess { hideKeys(field); show(it) }.onFailure { note.text = it.message } }
        field.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_DONE) { go(); true } else false }
        body.addView(field, lp(16))
        body.addView(row(button("Save") { go() }, button("Cancel", filled = false) { show(c) }), lp(14))
        body.addView(note, lp(8))
        field.requestFocus()
    }

    private val dim = Runnable { bright(false) }

    private fun bright(on: Boolean) {
        main.removeCallbacks(dim)
        if (on) main.postDelayed(dim, BRIGHT_MS)
        window.attributes = window.attributes.apply { screenBrightness = if (on) 1f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onDestroy() { main.removeCallbacksAndMessages(null); super.onDestroy() }

    // Android asks the person itself before it saves a network.
    private fun join(w: What.Wifi) {
        if (Build.VERSION.SDK_INT < 30) { open(Intent(Settings.ACTION_WIFI_SETTINGS)); return }
        val s = WifiNetworkSuggestion.Builder().setSsid(w.ssid).setIsHiddenSsid(w.hidden).apply {
            when (w.security.uppercase()) {
                "WPA", "WPA2" -> setWpa2Passphrase(w.password)
                "WPA3", "SAE" -> setWpa3Passphrase(w.password)
                else -> {}
            }
        }.build()
        open(Intent(Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(s)))
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Code", text))
    }

    private fun open(i: Intent) = runCatching { startActivity(i) }

    private fun nothing(why: String) {
        head(why, "")
        body.addView(button("Done") { finish() }, lp(18, wrap = true))
    }

    // ---- Parts -------------------------------------------------------------------------

    private fun head(title: String, line: String) {
        body.removeAllViews()
        body.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply { text = "‹"; textSize = 30f; setTextColor(look.ink); setPadding(0, 0, dp(14f).toInt(), dp(4f).toInt()); contentDescription = "Back"; setOnClickListener { finish() } })
            addView(TextView(context).apply { text = title; textSize = 28f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) })
        })
        if (line.isNotEmpty()) body.addView(words(line, 15f, look.soft), lp(8))
    }

    // White behind the code whatever the look, so every scanner reads it.
    private fun codeCard(text: String, format: String): View {
        val card = FrameLayout(this).apply {
            val c = dp(18f).toInt(); setPadding(c, c, c, c)
            background = GradientDrawable().apply { cornerRadius = dp(22f); setColor(Color.WHITE) }
        }
        val img = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = true; contentDescription = Art.kind(format) }
        card.addView(img, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        card.post {
            val w = card.width - card.paddingLeft - card.paddingRight
            val bmp = Art.draw(text, format, w, if (Art.square(format)) w else w / 2)
            if (bmp != null) img.setImageDrawable(BitmapDrawable(resources, bmp).apply { setFilterBitmap(false) })
            else card.addView(words("Boldly can't draw this kind of code", 15f, Color.DKGRAY), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        return card
    }

    private fun hideKeys(v: View) { getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0) }

    private fun lp(top: Int, wrap: Boolean = false) = LinearLayout.LayoutParams(if (wrap) -2 else -1, -2).apply { topMargin = dp(top.toFloat()).toInt() }

    private fun words(t: String, size: Float, colour: Int) = TextView(this).apply { text = t; textSize = size; setTextColor(colour) }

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
