package casa.cassidy.boldly.term

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import java.io.File
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A running shell: the real grid on one plain card over the strands, the
 * input pill and a short key row under the thumb. Hold the keys button for
 * every other key.
 */
class ShellActivity : Activity() {
    private lateinit var look: Look
    private lateinit var term: TerminalView
    private lateinit var field: EditText
    private lateinit var keys: Keys
    private var session: Session? = null
    private var ctrl = false
    private lateinit var ctrlKey: TextView
    private lateinit var caps: Caps
    private lateinit var where: TextView
    private lateinit var prompt: TextView
    private lateinit var pillBox: LinearLayout
    private lateinit var starters: android.widget.HorizontalScrollView
    private lateinit var chips: LinearLayout
    private lateinit var ghost: TextView
    /** Boldly's abilities for suggestions: name, its inputs and its title. */
    private var abilities: List<Triple<String, List<String>, String>> = emptyList()
    private val commands by lazy { (PATH.flatMap { File(it).list()?.toList() ?: emptyList() } + listOf("boldly", "what", "cd", "echo", "export", "exit")).distinct().sorted() }
    private lateinit var shellCaps: View
    private lateinit var title: TextView
    private var direct = false
    /** Type on the screen itself, at the real cursor (the box is the other way, from the keys helper). */
    private var onScreen = true
    private lateinit var keyRow: View
    private lateinit var termCard: FrameLayout
    private lateinit var sendBtn: View
    private lateinit var keysBtn: View
    private var histPos = 0
    private var wantFiles = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        look = Look.of(this)
        window.setDecorFitsSystemWindows(false)
        val id = intent.getIntExtra("id", -1)
        onScreen = getSharedPreferences("term", 0).getString("typing", "screen") == "screen"
        val placeId = intent.getStringExtra("place")
        val place = placeId?.let { Places.get(this, it) }
        session = Sessions.get(id) ?: if (place == null) Sessions.openPhone()?.also { intent.putExtra("id", it.id) } else null

        val root = FrameLayout(this)
        root.addView(strands(look), FrameLayout.LayoutParams(-1, -1))
        root.addView(Veil(this, look, if (look.dark) floatArrayOf(.92f, .86f, .5f) else floatArrayOf(.86f, .72f, .3f)), FrameLayout.LayoutParams(-1, -1))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false }
        // Header: back, SHELL over the place, then the host track.
        col.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply {
                setImageResource(R.drawable.g_back); setColorFilter(look.ink); scaleType = ImageView.ScaleType.CENTER
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dpi(40f), dpi(44f)).apply { leftMargin = -dpi(8f) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                shellCaps = caps(look, "SHELL", look.accent, 12f).apply { letterSpacing = .2f }
                addView(shellCaps)
                addView(LinearLayout(context).apply {
                    gravity = Gravity.BOTTOM
                    title = label(look, session?.place ?: place?.name ?: "This phone", 26f, 300).apply { letterSpacing = -.02f }
                    addView(title)
                    where = label(look, "home", 14f, 400, look.muted).apply {
                        setPadding(dpi(8f), dpi(8f), dpi(8f), dpi(3f)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.START
                        setOnClickListener { copyPath() }
                    }
                    addView(where, LinearLayout.LayoutParams(0, -2, 1f))
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(2f) })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dpi(4f) })
        }, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = dpi(16f); rightMargin = dpi(16f); topMargin = dpi(8f) })
        // The grid on a plain card.
        term = TerminalView(this, look).apply { session = this@ShellActivity.session; onTap = { showKeyboard() }; onChange = { changed() }; mouse = { k, c, r -> mouse(k, c, r) } }
        starters = starters()
        col.addView(FrameLayout(this).apply {
            termCard = this
            cardLook(look, 24f); clipToOutline = true
            addView(term, FrameLayout.LayoutParams(-1, -1))
        }, LinearLayout.LayoutParams(-1, 0, 1f).apply { leftMargin = dpi(12f); rightMargin = dpi(12f); topMargin = dpi(14f) })

        keys = Keys(this, look) { key(it) }
        keys.onTap = {
            if (imeOpen) getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(field.windowToken, 0)
            else { if (direct) arm(); showKeyboard() }
        }
        keys.switchText = if (onScreen) "Type in a box instead" else "Type on the screen instead"
        keys.onSwitch = {
            getSharedPreferences("term", 0).edit().putString("typing", if (onScreen) "box" else "screen").apply()
            recreate()
        }

        // Input pill.
        field = EditText(this).apply {
            background = null; textSize = 16f; typeface = Look.outfit(context, 400); setTextColor(look.ink); setHintTextColor(look.muted)
            hint = "Type a command"; isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            // Plain text with no suggestions. Not a password variation: password managers jump on those.
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            setPadding(0, 0, 0, 0)
            setOnEditorActionListener { _, a, e -> if (a == EditorInfo.IME_ACTION_SEND || e?.keyCode == KeyEvent.KEYCODE_ENTER) { submit(); true } else false }
            setOnKeyListener { _, code, e ->
                if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when {
                    // An empty box: in a program backspace goes to it, at the prompt it clears the shell's line.
                code == KeyEvent.KEYCODE_DEL && text.isEmpty() -> { send(if (direct) "\u007f" else "\u0015"); true }
                    code == KeyEvent.KEYCODE_ENTER -> { submit(); true }
                    else -> false
                }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable) {
                    if (guard) return
                    // Full-screen programs get every key at once. The box keeps one invisible
                    // character, so a keyboard that deletes text instead of sending a key
                    // (Gboard's backspace) still reaches the program as a backspace.
                    if (direct) {
                        val t = s.toString()
                        when {
                            t.isEmpty() -> send("\u007f")
                            t != MARK -> send(t.replace(MARK, ""))
                        }
                        arm(); return
                    }
                    if (onScreen) term.toBottom()
                    if (s.isNotEmpty() && ctrl) { val t = s.toString(); s.clear(); send(t); return }
                    if (s.contains('\n')) { guard = true; field.setText(s.toString().replace("\n", "")); guard = false; submit(); return }
                    suggest()
                }
            })
        }
        pillBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(18f), 0, dpi(6f), 0); cardLook(look, 25f)
            prompt = TextView(context).apply { text = "$ "; textSize = 15f; typeface = Look.mono(context, 500); setTextColor(look.green) }
            addView(prompt)
            // The most likely completion shows as faint text behind what's typed; Tab or → takes it.
            ghost = TextView(context).apply {
                textSize = 16f; typeface = Look.outfit(context, 400); setTextColor(look.muted and 0x00FFFFFF or 0x80000000.toInt())
                isSingleLine = true; setPadding(0, 0, 0, 0); includeFontPadding = field.includeFontPadding
            }
            toolRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            tools = android.widget.HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false; visibility = View.GONE; addView(toolRow)
            }
            addView(FrameLayout(context).apply {
                addView(ghost, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
                addView(field, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
                addView(tools, FrameLayout.LayoutParams(-1, -1))
            }, LinearLayout.LayoutParams(0, -1, 1f))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.g_apps); setColorFilter(look.accent); scaleType = ImageView.ScaleType.CENTER
                background = round(look.chip, dp(20f)); setOnClickListener { openCaps() }
                contentDescription = "Capabilities"
            }, LinearLayout.LayoutParams(dpi(40f), dpi(40f)).apply { rightMargin = dpi(6f) })
            keysBtn = keys.button()
            addView(keysBtn, LinearLayout.LayoutParams(dpi(40f), dpi(40f)).apply { rightMargin = dpi(6f) })
            sendBtn = ImageView(context).apply {
                setImageResource(R.drawable.g_send); setColorFilter(if (look.dark) look.paper else 0xFFFFFFFF.toInt()); scaleType = ImageView.ScaleType.CENTER
                background = round(look.accent, dp(20f)); setOnClickListener { submit() }
                setOnLongClickListener { openCaps(); true }
            }
            addView(sendBtn, LinearLayout.LayoutParams(dpi(40f), dpi(40f)))
        }
        // Starters: one row of small chips between the shell and the box, never over the shell's text.
        col.addView(starters, LinearLayout.LayoutParams(-1, dpi(42f)).apply { topMargin = dpi(6f) })
        col.addView(pillBox, LinearLayout.LayoutParams(-1, dpi(50f)).apply { leftMargin = dpi(12f); rightMargin = dpi(12f); topMargin = dpi(12f) })

        // Key row: a few keys for speed, the rest behind the keys button.
        caps = Caps(this, look, { run(it) }, { drop(it) })
        val row = LinearLayout(this).apply {
            keyRow = this
            orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false
            fun key(t: String, seq: String) = keyPill(t).apply { setOnClickListener { haptic(this); key(seq) } }
            // boldly: tap to pick an ability in the box, hold for the whole list.
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER; cardLook(look, 18f); elevation = dp(if (look.dark) 1f else 3f)
                addView(View(context).apply { background = round(look.green, dp(4f)) }, LinearLayout.LayoutParams(dpi(8f), dpi(8f)).apply { rightMargin = dpi(6f) })
                addView(label(look, "boldly", 14f, 600))
                setOnClickListener { haptic(this); if (direct) key("boldly") else { field.setText("boldly "); field.setSelection(7); showKeyboard() } }
                setOnLongClickListener { run("boldly"); true }
            }, LinearLayout.LayoutParams(0, -1, 1.7f).apply { leftMargin = dpi(3f); rightMargin = dpi(3f) })
            addView(key("Esc", "\u001b"), kp()); addView(key("Tab", "\t"), kp())
            ctrlKey = keyPill("Ctrl").apply { setOnClickListener { haptic(this); setCtrl(!ctrl) } }
            addView(ctrlKey, kp())
            addView(key("↑", "\u001b[A"), kp()); addView(key("↓", "\u001b[B"), kp())
            addView(keys.button(), kp())
        }
        col.addView(row, LinearLayout.LayoutParams(-1, dpi(36f)).apply { leftMargin = dpi(12f); rightMargin = dpi(12f); topMargin = dpi(12f); bottomMargin = dpi(16f) })

        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        writer = writer()
        root.addView(writer, FrameLayout.LayoutParams(-1, -1))
        root.addView(keys.panel, FrameLayout.LayoutParams(-1, -1))
        root.addView(caps.panel, FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { v, i ->
            val bars = i.getInsets(WindowInsets.Type.systemBars())
            val ime = i.getInsets(WindowInsets.Type.ime())
            col.setPadding(0, bars.top, 0, maxOf(bars.bottom, ime.bottom))
            writer.setPadding(0, bars.top, 0, maxOf(bars.bottom, ime.bottom))
            keys.bottomInset = maxOf(bars.bottom, ime.bottom); caps.bottomInset = keys.bottomInset
            // While typing, the header gives its room to the shell.
            val typing = ime.bottom > 0
            imeOpen = typing
            shellCaps.visibility = if (typing) View.GONE else View.VISIBLE
            title.textSize = if (typing) 20f else 26f; i
        }
        root.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        setContentView(root)
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        Tail.onLink = { runOnUiThread { suggest() } }
        if (place != null && session == null) connect(place, intent.getBooleanExtra("claude", false))
        else if (session == null) Toast.makeText(this, "Couldn't start the shell", 1).show()
        typingLayout()
        suggest()
        Thread { loadAbilities() }.start()
        histPos = session?.history?.size ?: 0
    }

    /** Claude Code on the computer, in tmux when it's there so it outlives lost signal and a locked phone. */
    // In a login shell, so PATH is the person's own. Not installed yet: say so and stay in a shell, where the row offers the one command.
    private val claudeCmd = "exec \"${'$'}SHELL\" -lic 'if ! command -v claude >/dev/null; then echo \"Claude Code isn'\\''t on this computer yet.\"; exec \"${'$'}SHELL\" -l; elif command -v tmux >/dev/null; then tmux new -A -s claude claude; else claude --continue || claude; fi'"

    /** Opens the place off the main thread; says plainly what went wrong. */
    private fun connect(p: Place, claude: Boolean) {
        where.text = "connecting"
        Thread {
            val (_, s, err) = Sessions.reach(this, p, if (claude) claudeCmd else "")
            runOnUiThread {
                if (s == null) {
                    where.text = "not connected"
                    val why = Tail.why(this, p, err)
                    if (why.startsWith("Tailscale is off")) offerTailscale() else Toast.makeText(this, why, 1).show()
                    return@runOnUiThread
                }
                session = s; intent.putExtra("id", s.id)
                term.session = s
                where.text = if (claude) "Claude Code" else p.host
                changed()
            }
        }.start()
    }

    /**
     * Claude Code, which runs on a computer: none yet opens Add a computer
     * for Claude, one opens Claude there, several offers each.
     */
    private fun claude() {
        val ps = Places.all(this)
        when (ps.size) {
            0 -> startActivity(Intent(this, PlaceActivity::class.java).putExtra("for", "claude"))
            1 -> startActivity(Intent(this, ShellActivity::class.java).putExtra("place", ps[0].id).putExtra("claude", true))
            else -> {
                if (caps.open) caps.hide()
                chips.removeAllViews(); starters.visibility = View.VISIBLE
                ps.forEach { p -> chip("Claude on ${p.name}", p.colour) { startActivity(Intent(this, ShellActivity::class.java).putExtra("place", p.id).putExtra("claude", true)) } }
                chip("Add a computer", look.muted) { startActivity(Intent(this, PlaceActivity::class.java).putExtra("for", "claude")) }
                starters.scrollTo(0, 0)
            }
        }
    }

    /** Tailscale is off: say so, with a button that opens it. */
    private fun offerTailscale() {
        where.text = "Tailscale is off"
        chips.removeAllViews(); starters.visibility = View.VISIBLE
        chip("Turn on Tailscale", look.accent) { Tail.open(this) }
        intent.getStringExtra("place")?.let { id -> Places.get(this, id)?.let { p -> chip("Try again", look.green) { connect(p, intent.getBooleanExtra("claude", false)) } } }
    }

    override fun onResume() {
        super.onResume()
        if (wantFiles && Environment.isExternalStorageManager()) { wantFiles = false; linkPhone(); run("cd ~/phone && ls") }
    }

    override fun onBackPressed() { if (writer.visibility == View.VISIBLE) writer.visibility = View.GONE else if (caps.open) caps.hide() else if (keys.panel.visibility == View.VISIBLE) keys.hide() else super.onBackPressed() }

    private fun kp() = LinearLayout.LayoutParams(0, -1, 1f).apply { leftMargin = dpi(3f); rightMargin = dpi(3f) }

    private fun keyPill(t: String) = TextView(this).apply {
        text = t; textSize = 13f; typeface = Look.mono(context); setTextColor(look.ink); gravity = Gravity.CENTER
        cardLook(look, 18f); elevation = dp(if (look.dark) 1f else 3f)
    }

    private fun setCtrl(on: Boolean) {
        ctrl = on
        ctrlKey.background = round(if (on) look.accent else look.card, dp(18f))
        ctrlKey.setTextColor(if (on) (if (look.dark) look.paper else 0xFFFFFFFF.toInt()) else look.ink)
    }

    private val PATH = listOf("/product/bin", "/system_ext/bin", "/system/bin", "/system/xbin", "/vendor/bin")

    /**
     * A running program waiting for a whole line at its own prompt (python's
     * >>> and ...): typed and edited like the shell's line, with its own
     * history, and Enter sends it.
     */
    private var reading: String? = null

    private fun readsLine(s: Session): String? {
        if (!s.busy || s.remote != null || live()) return null
        val st = IntArray(7); Native.state(s.handle, st)
        val buf = IntArray(st[1] * 4); val n = Native.rows(s.handle, st[4], 1, buf)
        val sb = StringBuilder(); for (i in 0 until n) { val cp = buf[i * 4]; sb.append(if (cp > 0) String(Character.toChars(cp)) else " ") }
        val line = sb.toString().trimEnd()
        return if ((line == ">>>" || line == "...") && st[3] == 4) "python" else null
    }

    private fun hist(s: Session) = reading?.let { s.lineHistory(it) } ?: s.history

    private fun live(): Boolean { val s = session ?: return false; val st = IntArray(7); Native.state(s.handle, st); return st[6] == 1 }

    private fun submit() {
        val s = session ?: return
        val t = field.text.toString().replace(MARK, ""); guard = true; field.text.clear(); guard = false
        if (direct) arm()
        val h = hist(s)
        if (!direct && t.isNotBlank()) {
            History.add(h, t)
            if (reading == null) s.sentAt = s.title
        }
        histPos = h.size
        s.used = true
        send(t + "\r")
        changed()
    }

    /**
     * One place to type. At the prompt, keys edit the box: symbols go in at the cursor,
     * up and down bring back earlier commands, Tab completes. While a program is running
     * or reading keys itself, every key goes straight to it.
     */
    private fun key(seq: String) {
        if (direct || ctrl) { send(seq); return }
        val e = field.text
        when (seq) {
            "\u001b[A" -> recall(-1)
            "\u001b[B" -> recall(1)
            "\u001b[D" -> field.setSelection(maxOf(0, field.selectionStart - 1))
            "\u001b[H" -> field.setSelection(0)
            "\u001b[F" -> field.setSelection(e.length)
            "\u001b" -> e.clear()
            "\t" -> if (!takeGhost()) complete()
            "\u001b[C" -> if (field.selectionEnd == e.length && takeGhost()) Unit else field.setSelection(minOf(e.length, field.selectionEnd + 1))
            "\u0003" -> { e.clear(); send(seq) }
            "\u007f" -> { val a = field.selectionStart; val b = field.selectionEnd; if (a != b) e.delete(minOf(a, b), maxOf(a, b)) else if (a > 0) e.delete(a - 1, a) else send("\u0015") }
            else -> if (seq.isNotEmpty() && seq.all { it >= ' ' && it != '\u007f' }) insert(seq) else send(seq)
        }
    }

    private fun insert(t: String) {
        val a = maxOf(0, field.selectionStart); val b = maxOf(0, field.selectionEnd)
        field.text.replace(minOf(a, b), maxOf(a, b), t)
    }

    private fun recall(d: Int) {
        val h = session?.let { hist(it) } ?: return
        histPos = (histPos + d).coerceIn(0, h.size)
        field.setText(if (histPos < h.size) h[histPos] else "")
        field.setSelection(field.text.length)
    }

    /** Tab in the box: command names for the first word, then file names in the shell's folder. */
    private fun complete() {
        val s = session ?: return
        val before = field.text.substring(0, maxOf(0, field.selectionStart))
        val start = before.lastIndexOf(' ') + 1
        val word = before.substring(start)
        val names: List<Pair<String, Boolean>> = if (start == 0 && !word.contains('/')) {
            PATH.flatMap { File(it).list()?.toList() ?: emptyList() }.plus(listOf("cd", "what", "echo", "export", "exit"))
                .filter { it.startsWith(word) }.distinct().map { it to false }
        } else {
            val dirPart = word.substringBeforeLast('/', "").let { if (word.contains('/')) "$it/" else "" }
            val base = when {
                dirPart.startsWith("~/") -> File(Sessions.home, dirPart.drop(2))
                dirPart == "~/" -> Sessions.home
                dirPart.startsWith("/") -> File(dirPart)
                else -> File(s.cwd, dirPart)
            }
            val leaf = word.substringAfterLast('/')
            (base.listFiles()?.toList() ?: emptyList()).filter { it.name.startsWith(leaf) && (leaf.startsWith(".") || !it.name.startsWith(".")) }
                .map { dirPart + it.name to it.isDirectory }
        }
        if (names.isEmpty()) { haptic(field); return }
        val pick = if (names.size == 1) names[0].first + (if (names[0].second) "/" else " ")
            else names.map { it.first }.reduce { a, b -> a.commonPrefixWith(b) }
        if (pick.length > word.length) field.text.replace(start, before.length, pick)
        else Toast.makeText(this, names.take(12).joinToString("  ") { it.first.substringAfterLast('/', it.first) } + if (names.size > 12) "  …" else "", 0).show()
    }

    /** Works out who gets the keys, and shows it on the box. */
    private fun changed() {
        val s = session ?: return
        if (s.remote == null) where.text = s.where
        else if (s.done && where.text != "disconnected") { where.text = "disconnected"; suggest() }
        else if (!s.done) lensTick()
        if (s.remote == null && (s.busy || shownTools.isNotEmpty())) lensTick()
        val r = readsLine(s)
        if (r != reading) { reading = r; histPos = hist(s).size }
        val d = (s.busy || live()) && r == null
        if (onScreen) place()
        if (d == direct) return
        direct = d
        if (onScreen) { place(); if (d) { val t = field.text.toString(); if (t.isNotEmpty()) send(t); arm() } else { guard = true; field.text.clear(); guard = false }; suggest(); return }
        prompt.text = if (d) "› " else "$ "
        prompt.setTextColor(if (d) look.accent else look.green)
        if (shownTools.isEmpty()) field.hint = if (d) "Keys go straight to the program" else "Type a command"
        pillBox.background = round(if (d) (if (look.dark) dk(0xFF1F6CC4.toInt()) else tint(0xFF1F6CC4.toInt(), .12f)) else look.card, dp(25f))
        if (d) { val t = field.text.toString(); if (t.isNotEmpty()) send(t); arm() } else { guard = true; field.text.clear(); guard = false }
        suggest()
    }

    private fun copyPath() {
        val p = session?.cwd ?: return
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("folder", p))
        Toast.makeText(this, "Copied $p", 0).show()
    }

    /** Runs a command as if typed in the box. */
    private fun run(cmd: String) {
        if (direct) { Toast.makeText(this, "Something is running. Stop it with ^C first", 0).show(); return }
        field.setText(cmd); submit()
    }

    private fun drop(cmd: String) { field.setText(cmd); field.setSelection(cmd.length); showKeyboard() }

    private fun starters() = android.widget.HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false; clipToPadding = false
        setPadding(dpi(12f), 0, dpi(12f), 0)
        chips = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        addView(chips, FrameLayout.LayoutParams(-2, -1))
    }

    private fun chip(t: String, dot: Int, act: () -> Unit) = chips.addView(LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(12f), 0, dpi(14f), 0)
        cardLook(look, 18f); elevation = dp(if (look.dark) 1f else 3f)
        addView(View(context).apply { background = round(dot, dp(4f)) }, LinearLayout.LayoutParams(dpi(8f), dpi(8f)).apply { rightMargin = dpi(8f) })
        addView(label(look, t, 14f, 500).apply { maxLines = 1 })
        setOnClickListener { act() }
    }, LinearLayout.LayoutParams(-2, dpi(34f)).apply { rightMargin = dpi(8f) })

    private var imeOpen = false
    private var guard = false
    private val MARK = "\u200B"

    /** In a program the box holds just the invisible mark, cursor after it. */
    private fun arm() {
        guard = true; field.setText(MARK); field.setSelection(1); guard = false
    }

    private lateinit var tools: android.widget.HorizontalScrollView
    private lateinit var toolRow: LinearLayout
    private var shownTools = ""

    private fun tool(t: String, colour: Int = look.ink, repeat: Boolean = false, act: () -> Unit) = toolRow.addView(TextView(this).apply {
        text = t; textSize = 14f; typeface = Look.outfit(context, 500); setTextColor(colour); gravity = Gravity.CENTER
        setPadding(dpi(11f), 0, dpi(11f), 0); background = round(look.chip, dp(16f)); minWidth = dpi(38f)
        if (!repeat) setOnClickListener { haptic(it); act() }
        else {
            // Held: again and again, faster, like a keyboard key.
            val again = object : Runnable { var n = 0; override fun run() { act(); n++; postDelayed(this, if (n < 6) 110 else 45) } }
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { haptic(v); act(); again.n = 0; v.postDelayed(again, 400) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.removeCallbacks(again)
                }
                true
            }
        }
    }, LinearLayout.LayoutParams(-2, dpi(34f)).apply { rightMargin = dpi(6f) })

    private fun modeLabel(t: String, colour: Int) = toolRow.addView(TextView(this).apply {
        text = t; textSize = 11f; typeface = Look.outfit(context, 600); letterSpacing = .14f; setTextColor(colour); gravity = Gravity.CENTER
        setPadding(dpi(2f), 0, dpi(8f), 0)
    }, LinearLayout.LayoutParams(-2, -1))

    /** The keys of the program in front, in the box. Same program and mode: left as is, so nothing jumps. */
    private fun showTools(prog: String) {
        if (prog == shownTools && tools.visibility == View.VISIBLE) return
        shownTools = prog
        val esc = "\u001b"
        toolRow.removeAllViews()
        when (prog) {
            "python" -> {
                modeLabel("PYTHON", look.accent)
                if (onScreen) tool("Write") { write() }
                tool("Tab") { key("    ") }
                tool("⌫", repeat = true) { key("\u007f") }
                tool("↑") { key("$esc[A") }; tool("↓") { key("$esc[B") }
                tool("←", repeat = true) { key("$esc[D") }; tool("→", repeat = true) { key("$esc[C") }
                for (c in listOf(":", "(", ")", "[", "]", "{", "}", "\"", "'", "=", ".", ",", "#")) tool(c) { key(c) }
                tool("Quit", look.coral) { field.text.clear(); send("exit()\r") }
            }
            "shell", "run" -> {
                // At the prompt or in anything else running: the keys a phone keyboard lacks.
                if (prog == "run") tool("Stop", look.coral) { send("\u0003") }
                tool("Write", look.accent) { write() }
                tool("⌫", repeat = true) { key("\u007f") }
                tool("←", repeat = true) { key("$esc[D") }; tool("→", repeat = true) { key("$esc[C") }
                tool("↑") { key("$esc[A") }; tool("↓") { key("$esc[B") }
                tool("Tab") { key("\t") }
                tool("Esc") { key(esc) }
                tool("Ctrl") { setCtrl(!ctrl) }
                ctrlKey = toolRow.getChildAt(toolRow.childCount - 1) as TextView
                tool("Paste") { paste() }
                if (prog == "shell") tool("boldly", look.green) { drop("boldly ") }
                for (c in listOf("|", "/", "~", "-", ">", "*", "$", "&", ";", "\"", "'")) tool(c) { key(c) }
            }
            "vim-insert" -> {
                tool("Done", look.accent) { send(esc) }
                if (onScreen) tool("Write") { write() }
                tool("⌫", repeat = true) { send("\u007f") }
                tool("←", repeat = true) { send("$esc[D") }; tool("→", repeat = true) { send("$esc[C") }
                tool("Save", look.green) { send("$esc:w\r") }
                tool("Tab") { send("\t") }
                tool("↑", repeat = true) { send("$esc[A") }; tool("↓", repeat = true) { send("$esc[B") }
                for (c in listOf("{", "}", "(", ")", "[", "]", "<", ">", "=", ";", ":", "\"", "'", "/", "\\", "|", "&", "$", "-", "_", "*", "#")) tool(c) { send(c) }
            }
            "swap" -> {
                modeLabel("UNSAVED WORK", look.coral)
                tool("Recover", look.green) { send("r") }
                tool("Open anyway", look.accent) { send("e") }
                tool("Read only") { send("o") }
                tool("Quit", look.coral) { send("q") }
            }
            "more" -> {
                tool("Continue", look.accent) { send(" ") }
                tool("Stop") { send("q") }
            }
            "enter" -> {
                tool("Continue", look.accent) { send("\r") }
            }
            "vim-visual" -> {
                tool("Copy", look.accent) { send("y") }
                tool("Cut", look.coral) { send("d") }
                tool("Paste") { send("p") }
                tool("Done") { send(esc) }
            }
            "vim-normal" -> {
                tool("Type", look.accent) { send("i"); showKeyboard() }
                tool("Save", look.green) { send(":w\r") }
                tool("Undo") { send("u") }
                // Before the cursor, as on a keyboard (plain Backspace only moves left here).
                tool("⌫", repeat = true) { send("X") }
                tool("←", repeat = true) { send("h") }; tool("→", repeat = true) { send("l") }
                tool("Redo") { send("\u0012") }
                tool("Find") { send("/"); showKeyboard() }
                tool("Copy line") { send("yy") }
                tool("Paste") { send("p") }
                tool("Delete line") { send("dd") }
                tool("Select") { send("v") }
                tool("Save & quit", look.green) { send(":wq\r") }
                tool("Quit", look.coral) { send(":q!\r") }
            }
            "less" -> {
                modeLabel("READING", look.accent)
                tool("Down") { send(" ") }; tool("Up") { send("b") }
                tool("Find") { send("/"); showKeyboard() }
                tool("Top") { send("g") }; tool("End") { send("G") }
                tool("Quit", look.coral) { send("q") }
            }
            "nano" -> {
                modeLabel("NANO", look.accent)
                tool("Save", look.green) { send("\u000f\r") }
                tool("Quit", look.coral) { send("\u0018") }
                tool("Find") { send("\u0017") }
                tool("Cut line") { send("\u000b") }; tool("Paste") { send("\u0015") }
                tool("Undo") { send("${esc}u") }
            }
            "htop" -> {
                modeLabel("HTOP", look.accent)
                tool("Find") { send("/") }; tool("Sort") { send("$esc[17~") }
                tool("Tree") { send("t") }; tool("Stop it") { send("$esc[20~") }
                tool("Quit", look.coral) { send("q") }
            }
        }
        keys.follow(prog)
        tools.visibility = View.VISIBLE; tools.scrollTo(0, 0)
        field.hint = ""; ghost.text = ""
        // The program's keys get the whole box: no prompt, grid or send while they show.
        if (onScreen) return
        for (i in 0 until pillBox.childCount) pillBox.getChildAt(i).let { if (it !is FrameLayout) it.visibility = View.GONE }
        pillBox.setPadding(dpi(8f), 0, dpi(8f), 0)
    }

    private fun hideTools() {
        if (onScreen) { showTools(if (atPrompt()) "shell" else "run"); return }
        if (tools.visibility != View.VISIBLE) return
        tools.visibility = View.GONE; shownTools = ""; keys.follow(null)
        for (i in 0 until pillBox.childCount) pillBox.getChildAt(i).visibility = View.VISIBLE
        pillBox.setPadding(dpi(18f), 0, dpi(6f), 0)
        field.hint = if (direct) "Keys go straight to the program" else "Type a command"
    }

    /** The shell is waiting for a line, typed on the screen at the prompt. */
    private fun atPrompt() = onScreen && !direct && session?.done == false

    /**
     * Typing on the screen: the line being typed sits on the grid at the
     * shell's own cursor, in the grid's own letters, and wraps there. Inside a
     * program it's invisible and every key goes straight to the program.
     */
    private fun place() {
        if (!onScreen || term.width == 0) return
        term.hideCursor = !direct
        field.alpha = if (direct) 0f else 1f
        val x = term.cursorX(); val w = (term.width - x - term.side).toInt().coerceAtLeast(dpi(40f))
        if (field.layoutParams.width != w) { field.layoutParams.width = w; field.requestLayout() }
        field.translationX = x
        // Scrolled up to read, the line goes down with the prompt instead of sitting over the text.
        val y = term.cursorY()
        field.translationY = if (y > term.height - term.bottom - term.lineH / 2) y else minOf(y, term.height - term.bottom - field.height).coerceAtLeast(0f)
    }

    /** Typing on the screen: no box, one row of keys with the capabilities and keyboard buttons. */
    private fun typingLayout() {
        keysBtn.visibility = if (onScreen) View.VISIBLE else View.GONE
        if (!onScreen) return
        keyRow.visibility = View.GONE
        prompt.visibility = View.GONE; sendBtn.visibility = View.GONE
        ghost.visibility = View.GONE
        // The line being typed moves onto the grid, in its letters, wrapping in place.
        (field.parent as ViewGroup).removeView(field)
        field.apply {
            typeface = Look.mono(context); setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, term.fontPx)
            lineHeight = term.lineH.toInt(); includeFontPadding = false
            // One line to the keyboard (Enter sends), wrapped on screen.
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setHorizontallyScrolling(false); maxLines = 8
            setBackgroundColor(look.card); hint = ""
            setPadding(0, 0, 0, 0)
        }
        termCard.addView(field, FrameLayout.LayoutParams(dpi(200f), -2, Gravity.TOP or Gravity.START))
        term.onDrawn = { place() }
        pillBox.setPadding(dpi(8f), 0, dpi(6f), 0)
        (starters.layoutParams as LinearLayout.LayoutParams).bottomMargin = 0
        (pillBox.layoutParams as LinearLayout.LayoutParams).bottomMargin = dpi(16f)
        term.onTap = { showKeyboard() }
        changed()
        hideTools()
    }

    private lateinit var writer: FrameLayout
    private lateinit var writing: EditText

    /** For something long, dictated or pasted: a full-height editor that puts its text at the cursor. */
    private fun writer() = FrameLayout(this).apply {
        visibility = View.GONE; isClickable = true
        setBackgroundColor(if (look.dark) 0xCC0B1020.toInt() else 0x661A2444)
        writing = EditText(context).apply {
            background = null; textSize = 17f; typeface = Look.outfit(context, 400); setTextColor(look.ink); setHintTextColor(look.muted)
            hint = "Write, dictate or paste. It goes in where the cursor is."
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setPadding(dpi(18f), dpi(16f), dpi(18f), dpi(16f))
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; cardLook(look, 24f); elevation = dp(16f)
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(18f), dpi(14f), dpi(10f), 0)
                addView(caps(look, "WRITE", look.accent, 12f).apply { letterSpacing = .2f }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(label(look, "Cancel", 15f, 500, look.muted).apply {
                    setPadding(dpi(14f), dpi(8f), dpi(14f), dpi(8f)); setOnClickListener { closeWriter() }
                })
                addView(label(look, "Put it in", 15f, 600, if (look.dark) look.paper else 0xFFFFFFFF.toInt()).apply {
                    background = round(look.accent, dp(18f)); setPadding(dpi(16f), dpi(8f), dpi(16f), dpi(8f))
                    setOnClickListener { val t = writing.text.toString(); closeWriter(); if (t.isNotEmpty()) send(t) }
                })
            })
            addView(writing, LinearLayout.LayoutParams(-1, 0, 1f))
        }, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dpi(12f), dpi(12f), dpi(12f), dpi(12f)) })
    }

    private fun write() {
        writing.setText(""); writer.visibility = View.VISIBLE
        writing.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(writing, 0)
    }

    private fun closeWriter() {
        writer.visibility = View.GONE
        field.requestFocus(); if (direct) arm()
    }

    /** Taps and drags as a mouse in vim (our vimrc turns its mouse on and says so in the title). */
    private fun mouse(kind: String, col: Int, row: Int): Boolean {
        val s = session ?: return false
        if (!s.title.startsWith("vim ")) return false
        fun click() { s.send("\u001b[<0;$col;${row}M"); s.send("\u001b[<0;$col;${row}m") }
        when (kind) {
            "tap" -> click()
            "double" -> { click(); click() }
            "up" -> s.send("\u001b[<64;$col;${row}M")
            "down" -> s.send("\u001b[<65;$col;${row}M")
        }
        return true
    }

    private class Sugg(val label: String, val line: String, val dot: Int)

    /**
     * The one row above the box: starters while it's empty, suggestions while typing.
     * Past commands, Boldly's abilities and their inputs, commands, then files.
     */
    private fun suggest() {
        chips.removeAllViews(); ghost.text = ""
        // Tailscale wants the person to check it's them: one button, then it carries on.
        if (Tail.link.isNotEmpty()) {
            starters.visibility = View.VISIBLE
            chip("Check it's you on Tailscale", look.accent) { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Tail.link))) }
            where.text = "waiting for Tailscale"
            return
        }
        // Claude Code asking something: its choices as buttons, a tap sends the number.
        session?.takeIf { (it.remote != null || it.busy) && !it.done }?.let { s ->
            val ask = Lens.ask(s)
            if (ask != null) {
                starters.visibility = View.VISIBLE
                ask.choices.forEachIndexed { i, (label, key) -> chip(label, if (i == 0) look.green else if (label.startsWith("No")) look.coral else look.accent) { send(key) } }
                if (ask.question.isNotEmpty()) where.text = ask.question
                starters.scrollTo(0, 0)
                return
            }
        }
        // A computer that dropped: one tap back in (tmux keeps Claude where it was).
        session?.takeIf { it.remote != null && it.done }?.let { s ->
            starters.visibility = View.VISIBLE
            chip("Reconnect to ${s.remote!!.name}", look.accent) { Sessions.close(s); session = null; connect(s.remote, s.command.isNotEmpty()) }
            chip("Back to start", look.muted) { finish() }
            return
        }
        // Claude Code isn't on the computer yet: the one command to install it, then start it.
        session?.takeIf { it.remote != null && !it.done && it.command.isNotEmpty() && it.screenText().contains("Claude Code isn't on this computer yet") }?.let {
            starters.visibility = View.VISIBLE
            chip("Install Claude Code", look.coral) { send("curl -fsSL https://claude.ai/install.sh | bash\r") }
            chip("Start Claude", look.accent) { send("claude\r") }
            starters.scrollTo(0, 0)
            return
        }
        // A full-screen program (vim, less, nano, htop): its keys go in the box itself.
        val prog = reading?.takeIf { onScreen } ?: session?.takeIf { !it.done }?.let { Lens.program(it) }
        if (prog != null) { showTools(prog); starters.visibility = View.INVISIBLE; return }
        hideTools()
        if (direct) { starters.visibility = View.INVISIBLE; return }
        starters.visibility = View.VISIBLE
        val text = field.text.toString()
        if (text.isEmpty()) {
            chip("What can I do here?", look.accent) { run("what") }
            chip("My phone's files", look.violet) { phoneFiles() }
            chip("Boldly", look.green) { run("boldly") }
            if (Scripts.names().isEmpty()) chip("Write your first plugin", look.violet) { run("boldly plugin new hello") }
            chip("Claude Code", look.coral) { claude() }
            chip("More", look.muted) { openCaps() }
            starters.scrollTo(0, 0)
            return
        }
        val out = linkedMapOf<String, Sugg>()
        fun add(x: Sugg) { if (x.line != text && x.line !in out) out[x.line] = x }
        session?.history?.asReversed()?.filter { it.startsWith(text) }?.take(3)?.forEach { add(Sugg(it, it, look.muted)) }
        val start = text.lastIndexOf(' ') + 1
        val word = text.substring(start)
        if (text.startsWith("boldly ")) {
            val rest = text.removePrefix("boldly ")
            if (!rest.contains(' ')) listOf("apps", "open", "show", "edit", "copy", "restore", "new", "save", "try", "watch", "doctor").filter { rest.isNotEmpty() && it.startsWith(rest) }.forEach { add(Sugg(it, "boldly $it ", look.muted)) }
            if (!rest.contains(' ')) abilities.filter { it.first.startsWith(rest) }.take(if (rest.isEmpty()) 40 else 8).forEach { (n, _, title) -> add(Sugg(title.ifEmpty { n }, "boldly $n ", look.green)) }
            else {
                val name = rest.substringBefore(' ')
                val used = rest.split(' ').drop(1).map { it.substringBefore('=') }.toSet()
                abilities.firstOrNull { it.first == name }?.second?.filter { it !in used && it.startsWith(word) }?.forEach { p -> add(Sugg("$p=", text.substring(0, start) + "$p=", look.green)) }
            }
        } else if (start == 0) {
            commands.filter { it.startsWith(word) }.sortedBy { it.length }.take(6).forEach { add(Sugg(it, "$it ", look.accent)) }
        } else {
            files(word).take(8).forEach { (name, dir) -> add(Sugg(name.substringAfterLast('/').ifEmpty { name } + if (dir) "/" else "", text.substring(0, start) + name + if (dir) "/" else " ", look.violet)) }
        }
        val list = out.values.take(if (text == "boldly ") 40 else 8)
        list.forEach { x -> chip(x.label, x.dot) { field.setText(x.line); field.setSelection(x.line.length) } }
        if (list.isEmpty()) starters.visibility = View.INVISIBLE
        starters.scrollTo(0, 0)
        // Faint completion only when it fits in the box.
        val top = list.firstOrNull { it.line.startsWith(text) }
        if (!onScreen && top != null && field.paint.measureText(top.line) < field.width - dp(8f)) {
            ghost.text = android.text.SpannableString(top.line).apply {
                setSpan(android.text.style.ForegroundColorSpan(0), 0, text.length, 0)
            }
        }
    }

    private var lastAsk = ""
    private var lensAt = 0L
    private var lensLater = false

    /** At most a few times a second: refresh the row if Claude's question changed. */
    private fun lensTick() {
        val now = System.currentTimeMillis()
        if (now - lensAt < 250) {
            if (!lensLater) { lensLater = true; term.postDelayed({ lensLater = false; lensTick() }, 260) }
            return
        }
        lensAt = now
        val k = session?.let { s -> Lens.ask(s)?.key ?: Lens.program(s) } ?: ""
        if (k != lastAsk) {
            lastAsk = k
            if (k.isEmpty()) session?.remote?.let { where.text = if (session?.command?.isNotEmpty() == true) "Claude Code" else it.host }
            suggest()
        }
    }

    private fun takeGhost(): Boolean {
        val g = ghost.text.toString()
        if (g.isEmpty() || g == field.text.toString()) return false
        field.setText(g); field.setSelection(g.length); return true
    }

    /** File names for a partly typed path, relative to the shell's folder. */
    private fun files(word: String): List<Pair<String, Boolean>> {
        val dirPart = if (word.contains('/')) word.substringBeforeLast('/') + "/" else ""
        val base = when {
            dirPart.startsWith("~/") -> File(Sessions.home, dirPart.drop(2))
            dirPart.startsWith("/") -> File(dirPart)
            else -> File(session?.cwd ?: Sessions.home.path, dirPart)
        }
        val leaf = word.substringAfterLast('/')
        return (base.listFiles()?.toList() ?: emptyList()).filter { it.name.startsWith(leaf) && (leaf.startsWith(".") || !it.name.startsWith(".")) }
            .sortedBy { it.name.lowercase() }.map { dirPart + it.name to it.isDirectory }
    }

    private fun loadAbilities() {
        val arr = Engine.ask(org.json.JSONObject().put("op", "list")).optJSONArray("caps") ?: return
        val list = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Triple(o.optString("name"), o.optJSONObject("params")?.keys()?.asSequence()?.toList() ?: emptyList(), o.optString("title"))
        }
        runOnUiThread { abilities = list }
    }

    private fun openCaps() {
        val c = 0xFF1F6CC4.toInt(); val v = 0xFF7B5CE6.toInt(); val g = 0xFF1E7F4F.toInt(); val o = 0xFFE8542A.toInt(); val m = 0xFF5A6480.toInt()
        fun sh(t: String, cmd: String) = Cap(t, cmd, g, R.drawable.g_term, cmd)
        val first = Scripts.names().isEmpty()
        val plugins = "PLUGINS" to listOf(
            if (first) Cap("Write your first plugin", "A short script that adds a capability, step by step", v, R.drawable.g_spark, "boldly plugin new hello")
            else Cap("Your plugins", "The scripts in ~/boldly/plugins", v, R.drawable.g_list, "boldly plugin"),
            Cap("How plugins work", "The commands, and what a plugin is", c, R.drawable.g_info, "boldly plugin help"),
        )
        val local = listOf(
            "GET GOING" to listOf(
                Cap("What can I do here?", "What this shell can and can't do", c, R.drawable.g_info, "what"),
                Cap("Phone files", if (allFiles) "Your phone's own files, asks once for access" else "A Terminal folder in Documents, shared with your other apps", v, R.drawable.g_folder, act = { phoneFiles() }),
                Cap("Claude Code", "Open it on your computer, or set that up", o, R.drawable.g_spark, act = { claude() }),
            ),
            plugins,
            "IN THIS TERMINAL" to listOf(
                Cap("Pick a file", "Copy a file from your phone into this folder", v, R.drawable.g_folder, act = { pickFile() }),
                Cap("Open an app", "Start any app on this phone", c, R.drawable.g_apps, act = { apps() }),
                Cap("Share the screen", "Send what's on screen to another app", o, R.drawable.g_share, act = { share() }),
                Cap("Copy the screen", "Put what's on screen on the clipboard", m, R.drawable.g_copy, act = { copyScreen() }),
                Cap("Paste", "Put the clipboard in the command box", m, R.drawable.g_copy, act = { paste() }),
            ),
            "SHELL" to listOf(
                sh("Files here", "ls -la"),
                sh("Where am I", "pwd"),
                sh("Go home", "cd ~"),
                sh("Space left", "df -h /data"),
                sh("What's running here", "ps"),
                sh("This phone", "echo \"\$(getprop ro.product.manufacturer) \$(getprop ro.product.model), Android \$(getprop ro.build.version.release)\""),
                sh("Date and time", "date"),
                sh("Is the internet up", "ping -c 3 1.1.1.1"),
                sh("Clear the screen", "clear"),
            ),
        )
        caps.show(local)
        // Boldly's live list goes in after Get going, as soon as Boldly answers.
        Thread {
            val r = Engine.ask(org.json.JSONObject().put("op", "list"))
            val live = boldlyGroups(r)
            runOnUiThread { if (caps.open) caps.show(local.take(2) + live + local.drop(2)) }
        }.start()
    }

    // ---- Making things: save what was run, then run, edit, add to home or delete it. ----

    /** The boldly capability lines in this shell's history, newest first, as steps. */
    private fun ranSteps(): List<Pair<String, org.json.JSONObject>> {
        val skip = setOf("list", "try", "doctor", "watch", "new", "save", "delete", "help", "run")
        return (session?.history ?: emptyList()).asReversed().filter { it.startsWith("boldly ") }.mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+")).drop(1)
            val name = parts.firstOrNull() ?: return@mapNotNull null
            if (name in skip || !name.contains('.')) return@mapNotNull null
            val with = org.json.JSONObject()
            for (a in parts.drop(1)) {
                val k = a.substringBefore('=', ""); if (k.isEmpty()) return@mapNotNull null
                val v = a.substringAfter('=')
                with.put(k, runCatching { org.json.JSONTokener(v).nextValue() }.getOrDefault(v))
            }
            line to org.json.JSONObject().put("call", name).put("with", with)
        }.distinctBy { it.first }.take(8)
    }

    private fun savePage() {
        val ran = ranSteps()
        val rows = mutableListOf<View>()
        if (ran.isEmpty()) {
            rows.add(label(look, "Run a capability first, for example boldly torch.set on=true, then come back here. Saving plain shell commands isn't ready yet.", 15f, 400, look.muted).apply { setPadding(dpi(8f), dpi(8f), dpi(8f), dpi(8f)) })
            caps.showPage("SAVE WHAT I RAN", rows); return
        }
        val picked = BooleanArray(ran.size) { it == 0 }
        rows.add(caps(look, "STEPS, IN ORDER").apply { setPadding(dpi(8f), dpi(6f), 0, dpi(4f)) })
        ran.asReversed().forEachIndexed { ri, (line, _) ->
            val i = ran.size - 1 - ri
            rows.add(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(12f), dpi(10f), dpi(12f), dpi(10f))
                val dot = View(context)
                fun paint() { background = round(if (picked[i]) (if (look.dark) dk(0xFF1F6CC4.toInt()) else tint(0xFF1F6CC4.toInt(), .12f)) else look.chip, dp(14f)); dot.background = round(if (picked[i]) look.accent else look.line, dp(5f)) }
                addView(dot, LinearLayout.LayoutParams(dpi(10f), dpi(10f)).apply { rightMargin = dpi(10f) })
                addView(TextView(context).apply { text = line.removePrefix("boldly "); textSize = 14f; typeface = Look.mono(context); setTextColor(look.ink) })
                paint(); setOnClickListener { picked[i] = !picked[i]; paint() }
            }, )
            (rows.last().layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = dpi(6f)
        }
        val name = EditText(this).apply {
            hint = "Name it, like Torch on"; textSize = 16f; typeface = Look.outfit(context, 500); setTextColor(look.ink); setHintTextColor(look.muted)
            isSingleLine = true; background = round(look.chip, dp(14f)); setPadding(dpi(14f), dpi(12f), dpi(14f), dpi(12f))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        rows.add(caps(look, "NAME").apply { setPadding(dpi(8f), dpi(10f), 0, dpi(4f)) }); rows.add(name)
        val glyphs = listOf("spark", "torch", "clock", "play", "bell", "folder", "battery", "volume")
        var glyph = "spark"
        rows.add(caps(look, "ICON").apply { setPadding(dpi(8f), dpi(10f), 0, dpi(4f)) })
        rows.add(LinearLayout(this).apply {
            val views = mutableListOf<Ring>()
            glyphs.forEach { g ->
                val r = Ring(context, look, look.coral, glyph(g), 36f).apply { elevation = 0f; alpha = if (g == glyph) 1f else .4f }
                r.setOnClickListener { glyph = g; views.forEach { it.alpha = .4f }; r.alpha = 1f }
                views.add(r); addView(r, LinearLayout.LayoutParams(dpi(36f), dpi(36f)).apply { rightMargin = dpi(8f) })
            }
        })
        fun steps() = org.json.JSONArray().apply { ran.indices.reversed().filter { picked[it] }.forEach { put(ran[it].second) } }
        rows.add(LinearLayout(this).apply {
            setPadding(0, dpi(14f), 0, dpi(4f))
            addView(pill(look, "Try", look.accent).apply { setOnClickListener {
                val lines = ran.indices.reversed().filter { picked[it] }.map { "boldly try " + ran[it].first.removePrefix("boldly ") }
                if (lines.isNotEmpty()) { caps.hide(); run(lines.joinToString(" && ")) }
            } }, LinearLayout.LayoutParams(0, dpi(46f), 1f).apply { rightMargin = dpi(8f) })
            addView(pill(look, "Save", look.coral, bold = true).apply { setOnClickListener {
                val title = name.text.toString().trim()
                val st = steps()
                if (title.isEmpty()) { name.error = "Give it a name"; return@setOnClickListener }
                if (st.length() == 0) { Toast.makeText(context, "Pick at least one step", 0).show(); return@setOnClickListener }
                save(title, glyph, st)
            } }, LinearLayout.LayoutParams(0, dpi(46f), 1f))
        })
        caps.showPage("SAVE WHAT I RAN", rows)
    }

    /** Boldly's apps, examples first: open one, read how it's made, or copy it to make your own. */
    private fun examplesPage() {
        Thread {
            val r = Engine.ask(org.json.JSONObject().put("op", "apps"))
            val arr = r.optJSONArray("apps")
            runOnUiThread {
                if (arr == null) { Toast.makeText(this, engineError(r, "Boldly didn't answer"), 1).show(); return@runOnUiThread }
                val list = (0 until arr.length()).map { arr.getJSONObject(it) }.sortedBy { if (it.optBoolean("example")) 0 else 1 }
                caps.showPage("START FROM AN EXAMPLE", list.map { a ->
                    val n = a.optString("name"); val t = a.optString("title", n)
                    val colour = runCatching { android.graphics.Color.parseColor(a.getString("colour")) }.getOrDefault(0xFF0E7C86.toInt())
                    capRow(Cap(t, if (a.optBoolean("example")) (if (a.optBoolean("edited")) "Example, changed by you" else "Example. Tap to see how it's made") else "Yours. Tap to change it", colour, glyph(a.optString("glyph")), act = {
                        caps.showPage(t.uppercase(), listOf(
                            Cap("Open it", "See it full screen in Boldly", colour, R.drawable.g_play, "boldly open $n"),
                            Cap("See how it's made", "Its files, here in the shell", 0xFF1F6CC4.toInt(), R.drawable.g_list, "boldly show $n"),
                            Cap("Change it", "Edit its files, with Try and Undo", look.coral, R.drawable.g_list, act = { startActivity(Intent(this, EditActivity::class.java).putExtra("app", n)) }),
                            Cap("Make my own copy", "Keep this one, start my-$n", 0xFF7B5CE6.toInt(), R.drawable.g_copy, "boldly copy $n my-$n"),
                        ).plus(if (a.optBoolean("example") && a.optBoolean("edited")) listOf(Cap("Restore", "Put it back how it came", look.muted, R.drawable.g_clock, "boldly restore $n")) else emptyList()).map { capRow(it) })
                    }))
                })
            }
        }.start()
    }

    private fun slug(t: String) = t.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "mine" }

    private fun save(title: String, glyph: String, steps: org.json.JSONArray) {
        val n = slug(title)
        Thread {
            val r = Engine.ask(org.json.JSONObject().put("op", "save").put("name", n).put("title", title).put("glyph", glyph).put("steps", steps).put("cause", "terminal"), 180_000)
            runOnUiThread {
                if (r.optBoolean("ok") || (r.has("name") && !r.has("error"))) savedPage(r.optString("name", n), title)
                else Toast.makeText(this, engineError(r, "Couldn't save it"), 1).show()
            }
        }.start()
    }

    private fun savedPage(n: String, title: String) {
        caps.showPage("SAVED", listOf(
            label(look, "$title is one of yours now, in Boldly and here.", 17f, 500).apply { setPadding(dpi(8f), dpi(8f), dpi(8f), dpi(4f)) },
            label(look, "Run it by name:", 14f, 400, look.muted).apply { setPadding(dpi(8f), dpi(6f), dpi(8f), dpi(2f)) },
            TextView(this).apply { text = "boldly $n"; textSize = 15f; typeface = Look.mono(context, 500); setTextColor(look.ink); setPadding(dpi(8f), 0, 0, dpi(10f)) },
            LinearLayout(this).apply {
                addView(pill(look, "Add to home", look.accent).apply { setOnClickListener { addHome(n) } }, LinearLayout.LayoutParams(0, dpi(46f), 1f).apply { rightMargin = dpi(8f) })
                addView(pill(look, "All apps", 0xFF0E7C86.toInt()).apply { setOnClickListener { allApps(n, true) } }, LinearLayout.LayoutParams(0, dpi(46f), 1f).apply { rightMargin = dpi(8f) })
                addView(pill(look, "Run it now", look.green).apply { setOnClickListener { caps.hide(); run("boldly $n") } }, LinearLayout.LayoutParams(0, dpi(46f), 1f))
            },
        ))
    }

    private fun yoursPage(n: String, title: String) {
        caps.showPage(title.uppercase(), listOf(
            Cap("Run", "boldly $n", look.green, R.drawable.g_play, "boldly $n"),
            Cap("Try", "See what it would do, without doing it", 0xFF1F6CC4.toInt(), R.drawable.g_info, "boldly try $n"),
            Cap("Edit", "Open it in Boldly's builder", 0xFF7B5CE6.toInt(), R.drawable.g_list, act = { putTogether(n) }),
            Cap("Add to home", "Put it on Boldly's home screen", 0xFF1F6CC4.toInt(), R.drawable.g_apps, act = { addHome(n) }),
            Cap("Show in All apps", "List it with your apps in Boldly", 0xFF0E7C86.toInt(), R.drawable.g_apps, act = { allApps(n, true) }),
            Cap("Delete", "Boldly will ask first", look.coral, R.drawable.g_copy, act = { simple("delete", n, "Deleted $title") }),
        ).map { capRow(it) })
    }

    private fun capRow(c: Cap): View = caps.rowFor(c)

    private fun addHome(n: String) = simple("home", n, "Added to home")

    private fun allApps(n: String, on: Boolean) {
        Thread {
            val r = Engine.ask(org.json.JSONObject().put("op", "allapps").put("name", n).put("on", on).put("cause", "terminal"), 180_000)
            runOnUiThread { Toast.makeText(this, if (r.optBoolean("ok")) "In All apps now" else engineError(r, "That didn't work"), 1).show() }
        }.start()
    }

    private fun simple(op: String, n: String, done: String) {
        Thread {
            val r = Engine.ask(org.json.JSONObject().put("op", op).put("name", n).put("cause", "terminal"), 180_000)
            runOnUiThread { Toast.makeText(this, if (r.optBoolean("ok")) done else engineError(r, "That didn't work"), 1).show() }
        }.start()
    }

    private fun engineError(r: org.json.JSONObject, fallback: String) = when {
        r.optBoolean("missing") -> "Boldly isn't installed"
        r.optBoolean("old") -> "Update Boldly for this"
        r.optString("error").contains("doesn't know") -> "This Boldly can't do that yet. It comes with the next Boldly build"
        else -> r.optString("error").ifEmpty { fallback }
    }

    /** Boldly's builder, prefilled when it can be. */
    private fun putTogether(n: String? = null) {
        val i = Intent("casa.cassidy.boldly.PUT_TOGETHER").setClassName(Engine.PKG, "${Engine.PKG}.HomeActivity").apply { if (n != null) putExtra("name", n) }
        if (runCatching { startActivity(i) }.isSuccess) return
        packageManager.getLaunchIntentForPackage(Engine.PKG)?.let { startActivity(it); Toast.makeText(this, "Hold Boldly's home, then Put together", 1).show() }
            ?: Toast.makeText(this, "Boldly isn't installed", 1).show()
    }


    /** Boldly's capabilities, one group per plugin. A tap runs it through the boldly command, so it shows in the shell. */
    private fun boldlyGroups(r: org.json.JSONObject): List<Pair<String, List<Cap>>> {
        val c = 0xFF1F6CC4.toInt()
        if (r.optBoolean("missing")) return listOf("BOLDLY" to listOf(Cap("Get Boldly", "Install Boldly to use this phone's capabilities here", c, R.drawable.g_info, act = {
            Toast.makeText(this, "Boldly isn't installed on this phone yet", 1).show()
        })))
        if (r.optBoolean("old")) return listOf("BOLDLY" to listOf(Cap("Update Boldly", "This Boldly is too old for capabilities", c, R.drawable.g_info, act = {
            Toast.makeText(this, "Update Boldly, then come back", 1).show()
        })))
        val arr = r.optJSONArray("caps") ?: return listOf("BOLDLY" to listOf(Cap("Boldly didn't answer", "Tap to open Boldly, then try again. Or run boldly doctor", c, R.drawable.g_info, act = {
            packageManager.getLaunchIntentForPackage(Engine.PKG)?.let { startActivity(it) }
        })))
        val palette = intArrayOf(0xFF1F6CC4.toInt(), 0xFF7B5CE6.toInt(), 0xFF0E7C86.toInt(), 0xFF8A6100.toInt(), 0xFF1E7F4F.toInt())
        val by = linkedMapOf<String, MutableList<Cap>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val verb = o.optString("name")
            val plugin = o.optString("groupTitle").ifEmpty { if (o.optString("kind") == "routine") "yours" else o.optString("source", "boldly") }
            val cmd = "boldly $verb"
            val needs = (o.optJSONObject("params")?.length() ?: 0) > 0
            // Boldly's group colour, so both apps match; our palette only for an older Boldly.
            val colour = runCatching { android.graphics.Color.parseColor(o.getString("colour")) }.getOrElse { if (plugin == "phone") palette[0] else palette[1 + Math.floorMod(plugin.hashCode(), palette.size - 1)] }
            val mine = o.optString("kind") == "routine"
            val cap = if (mine) Cap(o.optString("title", verb), o.optString("summary").ifEmpty { "Hold for Edit, Add to home, Delete" }, colour, glyph(o.optString("glyph")), cmd, hold = { yoursPage(verb, o.optString("title", verb)) })
                else if (needs) Cap(o.optString("title", verb), o.optString("summary", cmd), colour, glyph(o.optString("glyph")), act = { drop("$cmd ") })
                else Cap(o.optString("title", verb), o.optString("summary", cmd), colour, glyph(o.optString("glyph")), cmd)
            by.getOrPut(plugin.uppercase()) { mutableListOf() }.add(cap)
        }
        return by.map { it.key to it.value }
    }

    private fun glyph(word: String) = when (word) {
        "folder", "files" -> R.drawable.g_folder
        "apps", "app" -> R.drawable.g_apps
        "share", "send" -> R.drawable.g_share
        "clock", "timer", "alarm" -> R.drawable.g_clock
        "copy" -> R.drawable.g_copy
        "list" -> R.drawable.g_list
        "disk", "storage" -> R.drawable.g_disk
        "info" -> R.drawable.g_info
        "torch", "flashlight", "light" -> R.drawable.g_torch
        "battery" -> R.drawable.g_battery
        "music", "media", "play" -> R.drawable.g_play
        "volume", "sound" -> R.drawable.g_volume
        "bell", "notification", "notifications" -> R.drawable.g_bell
        else -> R.drawable.g_spark
    }

    /** Whether this build may ask for All files access (the Play build may not). */
    private val allFiles by lazy {
        packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.contains(android.Manifest.permission.MANAGE_EXTERNAL_STORAGE) == true
    }

    /**
     * ~/phone: the phone's shared storage, once the person allows All files access.
     * Without it (the Play build), a Terminal folder in Documents that file
     * managers, other apps and a computer over USB can see.
     */
    private fun phoneFiles() {
        if (!allFiles) { linkPhone(sharedFolder()); run("cd ~/phone && ls"); return }
        if (Environment.isExternalStorageManager()) { linkPhone(); run("cd ~/phone && ls"); return }
        wantFiles = true
        Toast.makeText(this, "Turn on access for Terminal, then come back", 1).show()
        startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
    }

    /** Documents/Terminal where Android lets apps write their own files there (11 and up), else the app's own folder. */
    private fun sharedFolder(): File {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val docs = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "Terminal")
            if (docs.isDirectory || docs.mkdirs()) return docs
        }
        return getExternalFilesDir(null) ?: filesDir
    }

    private fun linkPhone(to: File = Environment.getExternalStorageDirectory()) {
        val link = File(Sessions.home, "phone").toPath()
        val now = runCatching { java.nio.file.Files.readSymbolicLink(link) }.getOrNull()
        if (now == to.toPath()) return
        if (now != null) java.nio.file.Files.delete(link) else if (java.nio.file.Files.exists(link)) return
        runCatching { java.nio.file.Files.createSymbolicLink(link, to.toPath()) }
    }

    private fun pickFile() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }, 7)

    @Deprecated("Activity result")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data ?: return
        if (req != 7 || res != RESULT_OK) return
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?.replace('/', '_') ?: "file"
        val dir = File(session?.cwd ?: Sessions.home.path).takeIf { it.canWrite() } ?: Sessions.home
        Thread {
            contentResolver.openInputStream(uri)?.use { i -> File(dir, name).outputStream().use { i.copyTo(it) } }
            runOnUiThread { run("ls -l '" + File(dir, name).path.replace("'", "'\\''") + "'") }
        }.start()
    }

    private fun apps() {
        val pm = packageManager
        Thread {
            val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { Triple(it.loadLabel(pm).toString(), it.loadIcon(pm), it.activityInfo) }.sortedBy { it.first.lowercase() }
            runOnUiThread {
                caps.show(emptyList())
                caps.page("OPEN AN APP", list.map { (n, icon, ai) ->
                    caps.appRow(n, icon) { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(ai.packageName, ai.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                })
            }
        }.start()
    }

    private fun share() {
        val t = session?.screenText() ?: return
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t), "Share the screen"))
    }

    private fun copyScreen() {
        val t = session?.screenText() ?: return
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("screen", t))
        Toast.makeText(this, "Copied the screen", 0).show()
    }

    private fun paste() {
        val t = getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: return
        if (direct) send(t) else { insert(t); showKeyboard() }
    }

    /** Sends to the program. A sticky Ctrl turns the next letter into its control code. */
    fun send(s: String) {
        val sess = session ?: return
        var out = s
        if (ctrl && s.isNotEmpty()) {
            val ch = s[0].lowercaseChar()
            if (ch in 'a'..'z' || ch in "[\\]^_") { out = (ch.code and 0x1f).toChar() + s.substring(1) }
            setCtrl(false)
        }
        sess.send(out); term.toBottom()
    }

    private fun showKeyboard() {
        field.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
    }

    private fun haptic(v: View) = v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
}
