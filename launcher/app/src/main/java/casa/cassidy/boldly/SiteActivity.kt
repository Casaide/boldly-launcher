package casa.cassidy.boldly

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView

// A site plugin's website, shown to the person: where they sign in once (the
// hidden page then shares the sign-in), or just use the site. The same
// settings as the hidden page (desktop site if the plugin asks). The plugin's
// script isn't put in here: this page is only the person's.
class SiteActivity : Activity() {
    companion object {
        fun open(c: Context, plugin: String) = c.startActivity(Intent(c, SiteActivity::class.java).putExtra("plugin", plugin).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private var web: WebView? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val plugins = Engine.of(this).offers.plugins
        val p = plugins.byName(intent.getStringExtra("plugin").orEmpty()) ?: run { finish(); return }
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val look = Folder(this).read(night).look
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = 0; window.navigationBarColor = 0
        val dp = resources.displayMetrics.density
        val view = WebView(this).also { web = it }
        Sites.setUp(view, desktop = p.m.optBoolean("desktop"))
        view.webViewClient = object : WebViewClient() {
            // Signing in can pass through other sites (a Google or Microsoft account); only https.
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = r.url.scheme != "https"
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(look.paper)
            val pad = (16 * dp).toInt(); setPadding(pad, 0, pad, 0)
            addView(TextView(context).apply { text = p.title; textSize = 16f; setTextColor(look.ink); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(context).apply {
                text = "Done"; textSize = 15f; setTextColor(look.accent); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                val v = (12 * dp).toInt(); setPadding(v, v, v, v)
                setOnClickListener { finish() }
            })
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(look.paper)
            addView(bar, LinearLayout.LayoutParams(-1, (56 * dp).toInt()))
            addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
            setOnApplyWindowInsetsListener { v, ins ->
                val bars = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime())
                v.setPadding(0, bars.top, 0, bars.bottom); ins
            }
        }
        setContentView(root)
        view.loadUrl(p.m.optString("open").takeIf { it.startsWith("https://") } ?: p.site)
    }

    @Deprecated("Back")
    override fun onBackPressed() { val w = web; if (w != null && w.canGoBack()) w.goBack() else super.onBackPressed() }

    override fun onPause() { super.onPause(); CookieManager.getInstance().flush() }

    override fun onDestroy() { web?.destroy(); web = null; super.onDestroy() }
}
