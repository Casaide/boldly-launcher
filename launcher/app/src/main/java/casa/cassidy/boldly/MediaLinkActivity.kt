package casa.cassidy.boldly

import android.app.Activity
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

// Linking this phone to a Jellyfin server: its address, then a Quick
// Connect code to approve on another screen (no password typed here), or
// a name and password. What it keeps stays sealed on the phone (Jellyfin.kt).
class MediaLinkActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var look: Look
    private lateinit var body: LinearLayout
    private val jf by lazy { Jellyfin.of(this) }
    @Volatile private var waiting = false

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
            val art = Backgrounds.load(this, setup.background, Folder(this).dir, setup.dark)
            stage.background = BitmapDrawable(resources, Wash.sheet(this, stage.width.coerceAtLeast(1), stage.height.coerceAtLeast(1), look, strands, art))
        }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(body); isFillViewport = true }
        stage.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        stage.setOnApplyWindowInsetsListener { _, ins ->
            val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime())
            val p = dp(20f).toInt(); scroll.setPadding(p, bars.top + dp(8f).toInt(), p, bars.bottom + dp(20f).toInt()); ins
        }
        setContentView(stage)
        if (jf.linked) linked() else address()
    }

    override fun onDestroy() { super.onDestroy(); waiting = false; main.removeCallbacksAndMessages(null) }

    // ---- Steps -------------------------------------------------------------------------

    private fun head(title: String, line: String) {
        body.removeAllViews()
        body.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply { text = "‹"; textSize = 30f; setTextColor(look.ink); setPadding(0, 0, dp(14f).toInt(), dp(4f).toInt()); contentDescription = "Back"; setOnClickListener { finish() } })
            addView(TextView(context).apply { text = title; textSize = 28f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) })
        })
        body.addView(words(line, 15f, look.soft), lp(10))
    }

    private fun address() {
        head("Link Jellyfin", "Your films and series, from your Jellyfin server. Type its address as you would in a browser, such as your-server.ts.net. It stays on this phone.")
        val field = input("Server address", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        body.addView(field, lp(22))
        // Room for two lines kept from the start, so nothing below moves when it says something.
        val note = words("", 14f, look.soft).apply { minLines = 2 }
        val go = button("Find it") {}
        // The same address in the browser: shows whether it's the phone, the server or Boldly.
        val browse = button("Try it in the browser", filled = false) {
            runCatching {
                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(jf.base(field.text.toString()))))
            }.onFailure { note.text = "That address doesn't look right" }
        }.apply { visibility = View.GONE }
        // Exactly what Android said, to paste to whoever helps.
        val details = button("Copy details", filled = false) {
            val text = "Boldly ${packageManager.getPackageInfo(packageName, 0).versionName}, Android ${android.os.Build.VERSION.RELEASE}\n" + jf.lastDetail
            getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Boldly", text))
            note.text = "Copied. Paste it to " + (Agents(this).default()?.name ?: "whoever helps you") + "."
        }.apply { visibility = View.GONE }
        var busy = false
        val find = {
            if (!busy) {
                busy = true
                go.text = "Looking…"; note.text = ""
                getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
                val typed = field.text.toString()
                Thread {
                    val r = runCatching { jf.find(typed) }
                    main.post {
                        busy = false; go.text = "Find it"
                        r.onSuccess { s -> if (s.quick) quick(s) else password(s) }.onFailure { note.text = it.message ?: "Not found"; browse.visibility = View.VISIBLE; details.visibility = View.VISIBLE }
                    }
                }.start()
            }
        }
        go.setOnClickListener { find() }
        field.setOnEditorActionListener { _, a, _ -> if (a == EditorInfo.IME_ACTION_GO) { find(); true } else false }
        field.imeOptions = EditorInfo.IME_ACTION_GO
        body.addView(go, LinearLayout.LayoutParams(dp(150f).toInt(), -2).apply { topMargin = dp(14f).toInt() })
        body.addView(note, lp(12))
        body.addView(browse, lp(4, wrap = true))
        body.addView(details, lp(8, wrap = true))
        body.addView(words("On Tailscale? Use the server's Tailscale name or address. The phone needs Tailscale on to reach it.", 13f, look.soft), lp(28))
        field.requestFocus()
    }

    private fun quick(s: Jellyfin.Server) {
        head("Link ${s.name}", "Approve this phone from Jellyfin on another screen: your profile › Quick Connect, then type the code.")
        val code = words("…", 44f, look.ink).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); letterSpacing = 0.2f; gravity = Gravity.CENTER }
        body.addView(card(code), lp(22))
        val note = words("Waiting for the code to be approved…", 14f, look.soft)
        body.addView(note, lp(12))
        body.addView(button("Use a name and password instead", filled = false) { waiting = false; password(s) }, lp(24, wrap = true))
        waiting = true
        Thread {
            val start = runCatching { jf.quickStart(s) }
            main.post {
                start.onFailure { note.text = it.message; return@post }
                val (c, secret) = start.getOrThrow()
                code.text = c
                poll(s, secret, note)
            }
        }.start()
    }

    private fun poll(s: Jellyfin.Server, secret: String, note: TextView) {
        if (!waiting) return
        Thread {
            val r = runCatching { jf.quickCheck(s, secret) }
            main.post {
                if (!waiting) return@post
                r.onSuccess { done -> if (done) linked() else main.postDelayed({ poll(s, secret, note) }, 3000) }
                    .onFailure { note.text = it.message }
            }
        }.start()
    }

    private fun password(s: Jellyfin.Server) {
        head("Link ${s.name}", "Sign in as you do in Jellyfin. Boldly keeps a sign-in token, never the password.")
        val name = input("Name", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        val pass = input("Password", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        body.addView(name, lp(22)); body.addView(pass, lp(10))
        val note = words("", 14f, look.soft).apply { minLines = 2 }
        val go = button("Sign in") {}
        go.setOnClickListener {
            if (go.text != "Sign in") return@setOnClickListener
            go.text = "Signing in…"; note.text = ""
            val u = name.text.toString(); val p = pass.text.toString()
            pass.text.clear()
            Thread {
                val r = runCatching { jf.signIn(s, u, p) }
                main.post { go.text = "Sign in"; r.onSuccess { linked() }.onFailure { note.text = it.message } }
            }.start()
        }
        body.addView(go, LinearLayout.LayoutParams(dp(150f).toInt(), -2).apply { topMargin = dp(14f).toInt() }); body.addView(note, lp(12))
        name.requestFocus()
    }

    private fun linked() {
        waiting = false
        head("Jellyfin", "Linked as ${jf.who}. Your films and series are in Videos.")
        body.addView(button("Done") { finish() }, lp(22, wrap = true))
        body.addView(button("Unlink this phone", filled = false) { jf.unlink(); address() }, lp(12, wrap = true))
    }

    // ---- Parts -------------------------------------------------------------------------

    private fun lp(top: Int, wrap: Boolean = false) = LinearLayout.LayoutParams(if (wrap) -2 else -1, -2).apply { topMargin = dp(top.toFloat()).toInt() }

    private fun words(t: String, size: Float, colour: Int) = TextView(this).apply { text = t; textSize = size; setTextColor(colour) }

    private fun card(v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; val c = dp(22f).toInt(); setPadding(c, c, c, c)
        background = GradientDrawable().apply { cornerRadius = dp(22f); setColor(look.glass) }
        addView(v, LinearLayout.LayoutParams(-1, -2))
    }

    private fun input(hint: String, type: Int) = EditText(this).apply {
        this.hint = hint; inputType = type; textSize = 17f; setTextColor(look.ink); setHintTextColor(look.soft); isSingleLine = true
        val h = dp(16f).toInt(); setPadding(h, dp(14f).toInt(), h, dp(14f).toInt())
        background = GradientDrawable().apply { cornerRadius = dp(18f); setColor(look.glass); setStroke(dp(1f).toInt(), Wash.alpha(look.ink, 0.10f)) }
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
