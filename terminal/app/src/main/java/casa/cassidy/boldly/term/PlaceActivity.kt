package casa.cassidy.boldly.term

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Add a computer: a Mac or Linux. Tailscale is the easy way: its name and your
 * user are all it takes (Linux signs in through Tailscale SSH with no keys; a
 * Mac does the same once it runs Tailscale's open source version; keeping the
 * Mac app, it gets one line that turns on Remote Login for the phone's key only).
 * Off the tailnet it's plain SSH, and the first key is checked by hand.
 */
class PlaceActivity : Activity() {
    private lateinit var look: Look
    private var kind = "mac"
    private lateinit var steps: LinearLayout
    private lateinit var tabs: FrameLayout
    private lateinit var nameField: EditText
    private lateinit var host: EditText
    private lateinit var user: EditText
    private lateinit var status: TextView
    private lateinit var go: View
    private var seen = ""
    private var existingId: String? = null
    private var useKey = false
    /** On a Mac: Tailscale SSH through its open source version, or keep the Mac app and use the phone's key. */
    private var macApp = false
    private val forClaude get() = intent.getStringExtra("for") == "claude"
    private lateinit var others: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        look = Look.of(this)
        kind = intent.getStringExtra("kind") ?: "mac"
        window.setDecorFitsSystemWindows(false)
        val root = FrameLayout(this)
        root.addView(strands(look), FrameLayout.LayoutParams(-1, -1))
        root.addView(Veil(this, look, if (look.dark) floatArrayOf(.92f, .88f, .7f) else floatArrayOf(.86f, .8f, .6f)), FrameLayout.LayoutParams(-1, -1))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), 0, dpi(16f), dpi(24f)); clipChildren = false; clipToPadding = false }
        val scroll = ScrollView(this).apply { addView(col) }
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        col.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply {
                setImageResource(R.drawable.g_back); setColorFilter(look.ink); scaleType = ImageView.ScaleType.CENTER; setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dpi(40f), dpi(44f)).apply { leftMargin = -dpi(8f) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(caps(look, if (forClaude) "CLAUDE CODE" else "ADD A COMPUTER", look.accent, 12f).apply { letterSpacing = .2f })
                addView(label(look, if (forClaude) "Claude on your computer" else "Reach your computer", 26f, 300))
                if (forClaude) addView(label(look, "Claude Code runs on your Mac or Linux computer. Add it once, and Claude opens straight away.", 14f, 400, look.muted).apply { setPadding(0, dpi(4f), 0, 0) })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dpi(4f) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(8f) })

        tabs = FrameLayout(this)
        col.addView(tabs, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dpi(16f) })

        steps = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(steps, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(14f) })

        host = field("Its Tailscale name, like studio-mac")
        user = field("Your user name on it")
        nameField = field("Call it, like Mac (that's its command too)").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS }
        others = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        col.addView(card {
            addView(caps(look, "3 · WHICH ONE"))
            addView(others)
            addView(host, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(10f) })
            addView(user, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(8f) })
            addView(nameField, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(8f) })
            addView(label(look, "Not on Tailscale? Its address on your network works too, like mac.local or 192.168.1.20.", 13f, 400, look.muted).apply { setPadding(dpi(4f), dpi(8f), 0, 0) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(12f) })

        status = label(look, "", 14f, 400, look.muted).apply { setPadding(dpi(6f), dpi(12f), dpi(6f), 0) }
        col.addView(status)
        go = pill(look, "Connect", look.accent, bold = true).apply { setOnClickListener { connect() } }
        col.addView(go, LinearLayout.LayoutParams(-1, dpi(50f)).apply { topMargin = dpi(12f) })

        root.setOnApplyWindowInsetsListener { _, i ->
            val bars = i.getInsets(WindowInsets.Type.systemBars()); val ime = i.getInsets(WindowInsets.Type.ime())
            scroll.setPadding(0, bars.top, 0, maxOf(bars.bottom, ime.bottom)); i
        }
        root.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        setContentView(root)
        steps(if (kind == "mac") 0 else 1)
        findOthers()
    }

    override fun onResume() { super.onResume(); if (::tabs.isInitialized) steps(if (kind == "mac") 0 else 1) }

    /** The rest of the tailnet, as a computer already added sees it: tap one to fill it in. */
    private fun findOthers() {
        val via = Places.all(this).firstOrNull { it.hostKey.isNotEmpty() } ?: return
        Thread {
            val known = Places.all(this).map { it.host.substringBefore('.').lowercase() }.toSet()
            val list = Tail.peers(via).filter { it.host.lowercase() !in known && it.ip !in known }
            runOnUiThread {
                if (list.isEmpty()) return@runOnUiThread
                others.removeAllViews(); others.visibility = View.VISIBLE
                others.addView(label(look, "On your tailnet:", 14f, 400, look.muted).apply { setPadding(dpi(4f), dpi(8f), 0, dpi(6f)) })
                list.forEach { peer ->
                    others.addView(pill(look, peer.name + if (peer.online) "" else " · asleep", if (peer.kind == "mac") look.violet else 0xFFD6336C.toInt()).apply {
                        background = round(look.chip, dp(22f)); elevation = 0f; alpha = if (peer.online) 1f else .6f
                        setOnClickListener {
                            steps(if (peer.kind == "mac") 0 else 1)
                            host.setText(peer.host); user.setText(via.user)
                            nameField.setText(peer.name.replaceFirstChar { it.uppercase() })
                        }
                    }, LinearLayout.LayoutParams(-1, dpi(44f)).apply { bottomMargin = dpi(6f) })
                }
            }
        }.start()
    }

    private fun field(hint: String) = EditText(this).apply {
        this.hint = hint; textSize = 16f; typeface = Look.outfit(context, 400); setTextColor(look.ink); setHintTextColor(look.muted)
        isSingleLine = true; background = round(look.chip, dp(14f)); setPadding(dpi(14f), dpi(12f), dpi(14f), dpi(12f))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_URI
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }

    private fun card(fill: LinearLayout.() -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(14f), dpi(16f), dpi(16f)); cardLook(look, 20f); fill()
    }

    private fun copyRow(text: String) = LinearLayout(this).apply {
        addView(pill(look, "Copy", look.accent).apply { background = round(look.chip, dp(22f)); elevation = 0f; setOnClickListener {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("for your computer", text))
            Toast.makeText(context, "Copied", 0).show()
        } }, LinearLayout.LayoutParams(0, dpi(44f), 1f).apply { rightMargin = dpi(8f) })
        addView(pill(look, "Send to it", look.violet).apply { background = round(look.chip, dp(22f)); elevation = 0f; setOnClickListener {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Send the line to your computer"))
        } }, LinearLayout.LayoutParams(0, dpi(44f), 1f))
    }

    private fun code(text: String) = TextView(this).apply {
        this.text = text; textSize = 12f; typeface = Look.mono(context); setTextColor(look.ink); setTextIsSelectable(true)
        background = round(look.chip, dp(12f)); setPadding(dpi(12f), dpi(10f), dpi(12f), dpi(10f))
    }

    private fun says(t: String) = label(look, t, 15f, 400).apply { setPadding(0, dpi(8f), 0, dpi(10f)) }

    /** The steps for the chosen kind of computer. */
    private fun steps(i: Int) {
        kind = if (i == 1) "linux" else "mac"
        tabs.removeAllViews()
        tabs.addView(track(look, listOf("Mac", "Linux"), i) { steps(it) })
        val key = Ident.line()
        val keyLine = "mkdir -p ~/.ssh && chmod 700 ~/.ssh && touch ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys && { grep -qxF '$key' ~/.ssh/authorized_keys || echo '$key' >> ~/.ssh/authorized_keys; }"
        steps.removeAllViews()
        val on = Tail.on(this)
        steps.addView(card {
            addView(caps(look, "1 · TAILSCALE"))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(0, dpi(10f), 0, 0)
                addView(View(context).apply { background = round(if (on) look.green else look.coral, dp(5f)) }, LinearLayout.LayoutParams(dpi(10f), dpi(10f)).apply { rightMargin = dpi(10f) })
                addView(label(look, if (on) "On, on this phone" else if (Tail.installed(context)) "Off on this phone" else "Not on this phone yet", 16f, 500))
            })
            addView(says("Have it on the phone and the ${if (kind == "mac") "Mac" else "computer"}, signed in to the same account. Then its name works anywhere, at home or out."))
            if (!on) addView(pill(look, if (Tail.installed(context)) "Turn on Tailscale" else "Get Tailscale", look.accent, bold = true).apply { setOnClickListener { Tail.open(context) } }, LinearLayout.LayoutParams(-1, dpi(46f)))
        })
        if (kind == "mac") macSteps(keyLine)
        else {
            val line = if (useKey) keyLine else "sudo tailscale set --ssh"
            steps.addView(card {
                addView(caps(look, if (useKey) "2 · LET THIS PHONE IN" else "2 · TURN ON TAILSCALE SSH"))
                addView(says(if (useKey) "Run this once on it. It adds this phone's key; the secret half never leaves the phone." else "Run this once on it. After that the phone gets in through Tailscale, with no keys or passwords."))
                addView(code(line))
                addView(copyRow(line), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(10f) })
                addView(label(look, if (useKey) "Use Tailscale SSH instead" else "Not on Tailscale? Use this phone's key", 14f, 500, look.accent).apply {
                    setPadding(0, dpi(14f), 0, dpi(4f)); setOnClickListener { useKey = !useKey; steps(1) }
                })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(12f) })
        }
    }

    private fun step(title: String, fill: LinearLayout.() -> Unit) =
        steps.addView(card { addView(caps(look, title)); fill() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(12f) })

    private fun note(t: String) = label(look, t, 14f, 400, look.muted).apply { setPadding(0, dpi(8f), 0, 0) }

    private fun line(l: String): List<View> = listOf(code(l), copyRow(l).apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(10f) } })

    /**
     * A Mac. First choice: Tailscale SSH, which on a Mac needs Tailscale's open
     * source version in place of the Mac app; then SSH answers only on your
     * tailnet and there are no keys to look after. Keeping the Mac app: Remote
     * Login with this phone's key, and password sign-in off.
     */
    private fun macSteps(keyLine: String) {
        steps.addView(track(look, listOf("Tailscale SSH", "Keep the Mac app"), if (macApp) 1 else 0) { macApp = it == 1; steps(0) },
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dpi(12f) })
        if (!macApp) {
            step("2 · SWITCH TO TAILSCALE'S OPEN SOURCE VERSION") {
                addView(says("Only this version lets your phone in through Tailscale on a Mac. First quit Tailscale from the menu bar and move the app to the Trash: Tailscale says to run one version at a time. Then paste this in Terminal on the Mac."))
                line("brew install --formula tailscale && sudo brew services start tailscale && sudo tailscale up --ssh").forEach { addView(it) }
                addView(note("It needs Homebrew (brew.sh) and asks for your Mac password. Open the link it prints and sign in to the same account as this phone. The Mac joins as a new device, so you can remove its old entry in Tailscale's admin console.\n\nThis version has no menu bar icon and doesn't update itself: brew upgrade tailscale updates it."))
            }
            step("3 · NAMES ON THE MAC (IF YOU WANT THEM)") {
                addView(says("Your phone already finds the Mac. This is only for the Mac to reach your other computers by name, which this version doesn't set up by itself."))
                line("sudo networksetup -setdnsservers Wi-Fi 100.100.100.100").forEach { addView(it) }
                addView(note("While Tailscale is off, the Mac can't look up any names. To undo it: sudo networksetup -setdnsservers Wi-Fi empty"))
            }
            step("4 · ASK BEFORE LETTING THE PHONE IN") {
                addView(says("With check mode, Tailscale asks you to sign in again before it lets this phone in, every 12 hours. Then another app on the phone can't get in on its own. Terminal shows the sign-in as a button when it's needed."))
                addView(note("Tailscale's own rule has check mode on. If you've changed your rules, open Tailscale's admin console, Access controls, and find \"ssh\": \"action\": \"check\" asks first, \"accept\" doesn't."))
            }
            return
        }
        val conf = "/etc/ssh/sshd_config.d/000-boldly-keys-only.conf"
        val l = "sudo launchctl load -w /System/Library/LaunchDaemons/ssh.plist 2>/dev/null; $keyLine && printf 'PasswordAuthentication no\\nKbdInteractiveAuthentication no\\n' | sudo tee $conf >/dev/null && echo 'Done: this Mac lets your phone in, with keys only'"
        step("2 · LET THIS PHONE IN") {
            addView(says("Paste this once in Terminal on the Mac. It asks for your Mac password."))
            addView(note("It also turns off password sign-in over SSH for everyone on this Mac: after it, only keys get in. To undo that: sudo rm $conf"))
            line(l).forEach { addView(it) }
            addView(caps(look, "WHAT IT DOES").apply { setPadding(0, dpi(14f), 0, 0) })
            addView(note("Turns on Remote Login, the Mac's own way in.\nAdds this phone's key to the Mac, once: running it again changes nothing.\nTurns off password sign-in, so only keys get in.\nThe secret half of the key never leaves this phone.\n\nIf Remote Login stays off, turn it on in System Settings, General, Sharing."))
        }
    }

    private fun setGo(t: String, act: () -> Unit) {
        (go as LinearLayout).let { g -> (g.getChildAt(g.childCount - 1) as? TextView)?.text = t }
        go.setOnClickListener { act() }
    }

    /** Try it: the first time, show the computer's fingerprint to compare, then trust. */
    private fun connect() {
        val h = host.text.toString().trim(); val u = user.text.toString().trim()
        if (h.isEmpty() || u.isEmpty()) { status.text = "Fill in the address and your user name."; return }
        val hostPart = h.substringBefore(':'); val port = h.substringAfter(':', "22").toIntOrNull() ?: 22
        val name = nameField.text.toString().trim().ifEmpty { if (kind == "mac" && Places.byWord(this, "mac") == null) "Mac" else hostPart.substringBefore('.').replaceFirstChar { it.uppercase() } }
        val p = Place(existingId ?: java.util.UUID.randomUUID().toString().take(8), kind, name, hostPart, port, u, seen)
        status.text = "Reaching $hostPart"
        Tail.onLink = { runOnUiThread {
            if (Tail.link.isEmpty()) return@runOnUiThread
            status.text = "Tailscale wants you to check it's you. It carries on by itself once you have."
            setGo("Check it's you on Tailscale") { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Tail.link))) }
        } }
        Thread {
            val (saved, s, err) = Sessions.reach(this, p, "true")
            s?.let { Sessions.close(it) }
            runOnUiThread {
                setGo(if (seen.isEmpty()) "Connect" else "Trust and connect") { connect() }
                when {
                    s != null -> { Places.put(this, saved); Toast.makeText(this, "$name is ready. Type ${Tail.word(name)} in your phone's shell to reach it", 1).show(); startActivity(Intent(this, ShellActivity::class.java).putExtra("place", saved.id).putExtra("claude", forClaude)); finish() }
                    err.startsWith("unknown ") -> {
                        seen = err.removePrefix("unknown ")
                        status.text = "First time here. Check that this matches on the ${if (kind == "mac") "Mac" else "computer"} (run: ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub):\n\n$seen\n\nIf it matches, tap Trust and connect."
                        setGo("Trust and connect") { connect() }
                    }
                    else -> {
                        val why = Tail.why(this, p, err)
                        status.text = why + "."
                        if (why.startsWith("Tailscale is off")) setGo("Turn on Tailscale") { Tail.open(this); setGo("Connect") { connect() } }
                    }
                }
            }
        }.start()
    }
}
