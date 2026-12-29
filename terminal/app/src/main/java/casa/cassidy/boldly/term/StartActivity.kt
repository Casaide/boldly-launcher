package casa.cassidy.boldly.term

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** Start: "Where to?" Places as round icons, then Carry on cards for running sessions. */
class StartActivity : Activity() {
    private lateinit var look: Look
    private lateinit var cards: LinearLayout
    private lateinit var sub: TextView
    private lateinit var places: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        look = Look.of(this)
        window.setDecorFitsSystemWindows(false)
        java.io.File(filesDir, "crash.txt").takeIf { it.exists() }?.let { f ->
            val details = f.readText(); f.delete()
            android.app.AlertDialog.Builder(this)
                .setTitle("Terminal closed by mistake")
                .setMessage("Sorry about that. Copy the details and send them, and it gets fixed.")
                .setPositiveButton("Copy details") { _, _ ->
                    getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Terminal crash", details))
                    android.widget.Toast.makeText(this, "Copied", 0).show()
                }
                .setNegativeButton("Close", null).show()
        }
        val outer = FrameLayout(this)
        outer.addView(strands(look), FrameLayout.LayoutParams(-1, -1))
        val root = FrameLayout(this)
        outer.addView(root, FrameLayout.LayoutParams(-1, -1))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(caps(look, "TERMINAL", look.accent, 15f).apply { letterSpacing = .2f })
            addView(label(look, "Where to?", 44f, 300).apply { letterSpacing = -.03f; setPadding(0, dpi(10f), 0, 0) })
            addView(label(look, "Pick a place to start.", 17f, 400, look.muted).apply { setPadding(0, dpi(8f), 0, 0); setShadowLayer(dp(8f), 0f, 0f, look.paper) }.also { sub = it })
        }
        root.addView(top, FrameLayout.LayoutParams(-1, -2).apply { leftMargin = dpi(28f); rightMargin = dpi(28f); topMargin = dpi(64f) })

        // This phone, every computer set up so far, then Add.
        places = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_HORIZONTAL }
        val placesScroll = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; isFillViewport = true; addView(places) }
        root.addView(placesScroll, FrameLayout.LayoutParams(-1, -2).apply { topMargin = dpi(262f) })

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            cards = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            addView(cards)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(pill(look, "New on this phone", look.accent, bold = true).apply { setOnClickListener { open(null) } },
                    LinearLayout.LayoutParams(0, dpi(48f), 1f))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(10f) })
        }
        root.addView(bottom, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { leftMargin = dpi(16f); rightMargin = dpi(16f); bottomMargin = dpi(28f) })
        outer.setOnApplyWindowInsetsListener { _, i ->
            val bars = i.getInsets(WindowInsets.Type.systemBars())
            root.setPadding(0, bars.top, 0, bars.bottom); i
        }
        setContentView(outer)
    }

    override fun onResume() { super.onResume(); Sessions.prune(); fillPlaces(); fillCards() }

    private fun fillPlaces() {
        places.removeAllViews()
        places.addView(place("This phone", 0xFF1F6CC4.toInt(), R.drawable.g_phone) { open(null) })
        for (p in Places.all(this)) {
            places.addView(place(p.name, p.colour, p.glyph) { startActivity(Intent(this, ShellActivity::class.java).putExtra("place", p.id)) }.apply {
                setOnLongClickListener { placeMenu(p); true }
            })
        }
        places.addView(place("Add", 0xFF5A6480.toInt(), R.drawable.g_plus) { startActivity(Intent(this, PlaceActivity::class.java)) })
    }

    private fun place(name: String, colour: Int, glyph: Int, setUp: Boolean = false, click: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        clipChildren = false; clipToPadding = false
        addView(Ring(context, look, colour, glyph, 60f).apply { if (setUp) alpha = .55f }, LinearLayout.LayoutParams(dpi(60f), dpi(60f)))
        addView(label(look, name, 13f, 600).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dpi(86f)
            gravity = Gravity.CENTER; setPadding(0, dpi(7f), 0, 0); setShadowLayer(dp(6f), 0f, 0f, look.paper)
        }, LinearLayout.LayoutParams(-2, -2))
        if (setUp) addView(label(look, "Set up", 12f, 500, look.accent).apply {
            gravity = Gravity.CENTER; setPadding(0, dpi(2f), 0, 0); setShadowLayer(dp(6f), 0f, 0f, look.paper)
        }, LinearLayout.LayoutParams(-2, -2))
        setOnClickListener { click() }
        layoutParams = LinearLayout.LayoutParams(dpi(92f), -2)
    }

    private fun fillCards() {
        cards.removeAllViews()
        sub.text = if (Sessions.all.isEmpty()) "Pick a place to start." else "Pick a place, or carry on below."
        if (Sessions.all.isEmpty()) return
        cards.addView(caps(look, "CARRY ON", look.ink).apply { setPadding(dpi(6f), 0, 0, dpi(10f)); setShadowLayer(dp(6f), 0f, 0f, look.paper) })
        Sessions.all.take(3).forEach { s ->
            cards.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dpi(14f), dpi(12f), dpi(14f), dpi(12f)); cardLook(look, 18f)
                addView(Ring(context, look, 0xFF1F6CC4.toInt(), R.drawable.g_phone, 40f).apply { elevation = 0f }, LinearLayout.LayoutParams(dpi(40f), dpi(40f)))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(LinearLayout(context).apply {
                        addView(label(look, "Shell", 15f, 600), LinearLayout.LayoutParams(0, -2, 1f))
                        addView(label(look, ago(s.started), 13f, 400, look.muted))
                    })
                    addView(label(look, "${s.place} · home", 13f, 400, look.muted).apply { setPadding(0, dpi(2f), 0, 0) })
                    addView(TextView(context).apply {
                        text = s.lastLine().ifEmpty { "$" }; textSize = 12f; typeface = Look.mono(context); setTextColor(look.muted)
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dpi(4f), 0, 0)
                    })
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dpi(12f) })
                setOnClickListener { open(s) }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dpi(10f) })
        }
    }

    private fun ago(t: Long): String {
        val m = (System.currentTimeMillis() - t) / 60000
        return when { m < 1 -> "now"; m < 60 -> "${m}m"; else -> "${m / 60}h" }
    }

    private fun open(s: Session?) {
        startActivity(Intent(this, ShellActivity::class.java).putExtra("id", s?.id ?: -1))
    }

    /** Hold a place: Claude Code there, a shell, or set it up again. */
    private fun placeMenu(p: Place) {
        val items = arrayOf("Claude on ${p.name}", "Shell on ${p.name}", "Rename", "Remove")
        android.app.AlertDialog.Builder(this).setItems(items) { _, i ->
            when (i) {
                0 -> startActivity(Intent(this, ShellActivity::class.java).putExtra("place", p.id).putExtra("claude", true))
                1 -> startActivity(Intent(this, ShellActivity::class.java).putExtra("place", p.id))
                2 -> {
                    val f = android.widget.EditText(this).apply { setText(p.name); setSelection(p.name.length) }
                    android.app.AlertDialog.Builder(this).setTitle("Rename").setView(f)
                        .setPositiveButton("Save") { _, _ -> f.text.toString().trim().takeIf { it.isNotEmpty() }?.let { Places.rename(this, p.id, it); fillPlaces() } }
                        .setNegativeButton("Cancel", null).show()
                }
                3 -> android.app.AlertDialog.Builder(this).setMessage("Remove ${p.name} from Terminal?")
                    .setPositiveButton("Remove") { _, _ -> Places.remove(this, p.id); fillPlaces() }.setNegativeButton("Cancel", null).show()
            }
        }.show()
    }
}

