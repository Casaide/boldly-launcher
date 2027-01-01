package casa.cassidy.boldly.link

import android.app.Activity
import android.content.ClipboardManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import casa.cassidy.boldly.Look
import casa.cassidy.boldly.Wash
import casa.cassidy.boldly.dp
import java.util.concurrent.Executors

// Link Boldly with Claude: opened from an anypath://add link (tapped, or
// scanned with any QR app), or with the link copied, from the hold menu.
// It shows both keys so they can be compared with the machine's screen, and
// only Link sends anything: the sealed hello that tells the machine where
// Boldly listens. After that, only that machine's key can change the home.
class LinkActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val look = Look.DEFAULT

    private var asked = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        intent.dataString?.let { asked = true; ask(it) } ?: show("Link with your computer", emptyList(), null)
    }

    // Android lets an app read the clipboard only once its window has focus.
    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        if (!focus || asked) return
        asked = true
        ask((getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString())
    }

    private fun ask(given: String?) {
        val peer = given?.let { Courier.invite(it) }
        if (peer == null) return show("Link with your computer", listOf("Copy the link that `anypath link` shows on your computer (it starts with anypath://add), then open this again. Or scan its code with your camera."), null)
        val linked = Link.peers(this)
        if (linked.size >= Link.MOST && linked.none { it.key == peer.key }) return show("Already ${Link.MOST} linked", listOf("Hold home and stop one of them first."), null)
        io.execute {
            val ours = Link.ours(this)
            runOnUiThread {
                show("Link with ${peer.name.ifEmpty { "this computer" }}?", listOf(
                    "It will be able to change your home screen files: home, dock, theme and widgets. Each change shows on home with Undo.",
                    "Its key: ${Npub.short(peer.key)}",
                    "This phone: $ours",
                    "Check the computer shows this phone's key before you say yes there.",
                ), "Link" to {
                    Link.pair(this, peer) { ok ->
                        if (ok) show("Linked", listOf("Messages from ${peer.name.ifEmpty { "the computer" }} reach Boldly while it is on screen. Hold home to stop."), null)
                        else show("Couldn't reach it", listOf("None of its relays took the message. Nothing was linked; try again when online."), null)
                    }
                })
            }
        }
    }

    private fun show(title: String, lines: List<String>, action: Pair<String, () -> Unit>?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Wash.panel(this@LinkActivity, look, Wash.STRANDS, dp(28f))
            elevation = dp(12f)
            val p = dp(22f).toInt()
            setPadding(p, p, p, dp(12f).toInt())
            isClickable = true
        }
        fun text(t: String, size: Float, colour: Int, bold: Boolean = false) = TextView(this).apply {
            text = t; textSize = size; setTextColor(colour); setLineSpacing(0f, 1.15f)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        box.addView(text(title, 22f, look.ink, true))
        lines.forEach { box.addView(text(it, 16f, if (it.contains("npub1")) look.ink else look.soft).apply { setPadding(0, dp(8f).toInt(), 0, 0); setTextIsSelectable(true) }) }
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, dp(14f).toInt(), 0, 0) }
        fun button(t: String, filled: Boolean, run: () -> Unit) = TextView(this).apply {
            text = t; textSize = 16f; gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (filled) 0xFFFFFFFF.toInt() else look.accent)
            val p = dp(20f).toInt(); setPadding(p, dp(12f).toInt(), p, dp(12f).toInt())
            if (filled) background = GradientDrawable().apply { cornerRadius = dp(24f); setColor(look.accent) }
            setOnClickListener { run() }
        }
        buttons.addView(button(if (action == null) "Close" else "Not now", false) { finish() })
        action?.let { (label, run) -> var sent = false; buttons.addView(button(label, true) { if (!sent) { sent = true; run() } }) }
        box.addView(buttons)
        val root = FrameLayout(this).apply {
            setBackgroundColor(0x66101626)
            setOnClickListener { finish() }
            addView(box, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { val m = dp(12f).toInt(); setMargins(m, dp(80f).toInt(), m, m) })
            setOnApplyWindowInsetsListener { v, insets ->
                val b = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(0, b.top, 0, b.bottom)
                insets
            }
        }
        window.setDecorFitsSystemWindows(false)
        setContentView(root)
    }
}
