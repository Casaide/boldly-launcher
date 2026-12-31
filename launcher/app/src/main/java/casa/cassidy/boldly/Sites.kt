package casa.cassidy.boldly

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Site plugins: a website, signed in once by the person (SiteActivity), kept
// in a hidden web page while it's in use. The plugin's script is put in
// before the page's own, on the plugin's site only, and talks to Boldly
// through one message channel that only that site's main frame can use
// (androidx.webkit): Boldly sends {id, verb, params}, the script answers
// {id, ok, result | error}. Nothing is exposed to other sites or frames.
class Sites(private val context: Context) {
    private class Page(val view: WebView, val origin: String) {
        @Volatile var proxy: JavaScriptReplyProxy? = null
        @Volatile var ready = CountDownLatch(1)
        // The site sent the page somewhere else (a sign-in page): it needs the person.
        @Volatile var away: String? = null
        @Volatile var used = System.currentTimeMillis()
    }

    private val main = Handler(Looper.getMainLooper())
    private val pages = HashMap<String, Page>()
    private val waiting = ConcurrentHashMap<Int, (JSONObject) -> Unit>()
    @Volatile private var next = 1

    fun call(p: Plugins.Plugin, verb: String, params: JSONObject): Any? {
        if (Looper.myLooper() == Looper.getMainLooper()) throw Problem("Boldly can't ask ${p.title} from here")
        if (!supported()) throw Problem("This phone's web view is too old for website plugins. Update Android System WebView, then try again.")
        var page: Page? = null
        val made = CountDownLatch(1)
        main.post { page = runCatching { open(p) }.getOrNull(); made.countDown() }
        made.await(10, TimeUnit.SECONDS)
        val pg = page ?: throw Problem("${p.title} couldn't open")
        pg.used = System.currentTimeMillis()
        if (!pg.ready.await(25, TimeUnit.SECONDS) || pg.proxy == null) {
            main.post { close(p.name) }
            throw Problem(if (pg.away != null) signIn(p) else "${p.title} didn't load. Check the connection, then try again.")
        }
        val id = next++
        val done = CountDownLatch(1)
        var answer: JSONObject? = null
        waiting[id] = { a -> answer = a; done.countDown() }
        main.post { runCatching { pg.proxy?.postMessage(JSONObject().put("id", id).put("verb", verb).put("params", params).toString()) } }
        val came = done.await(30, TimeUnit.SECONDS)
        waiting.remove(id)
        val a = answer
        if (!came || a == null) throw Problem(if (pg.away != null) signIn(p) else "${p.title} didn't answer")
        if (!a.optBoolean("ok")) {
            val e = a.optString("error")
            throw Problem(if (e.equals("signin", true)) signIn(p) else "${p.title}: ${e.ifEmpty { "that didn't work" }}")
        }
        return a.opt("result")
    }

    private fun signIn(p: Plugins.Plugin) = "Sign in to ${p.title} first: hold one of its capabilities and choose Open ${p.title}."

    private fun supported() = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    // On the main thread: the plugin's page, made once and kept a few minutes after its last use.
    @SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
    private fun open(p: Plugins.Plugin): Page {
        pages[p.name]?.let { if (it.away == null) return it; close(p.name) }
        val site = Uri.parse(p.site)
        val origin = "${site.scheme}://${site.host}"
        val view = WebView(context)
        val page = Page(view, origin)
        setUp(view, desktop = p.m.optBoolean("desktop"))
        val hosts = p.reaches
        view.webViewClient = object : WebViewClient() {
            // The hidden page stays on the plugin's own sites; anything else (a sign-in page elsewhere) means the person is needed.
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                if (!r.isForMainFrame) return false
                val ok = r.url.scheme == "https" && allowed(r.url.host, hosts)
                if (!ok) { page.away = r.url.toString(); page.ready.countDown() }
                return !ok
            }
            override fun onPageStarted(v: WebView, url: String, favicon: android.graphics.Bitmap?) {
                page.proxy = null
                if (page.ready.count == 0L) page.ready = CountDownLatch(1)
                if (!url.startsWith(origin)) page.away = url
            }
        }
        WebViewCompat.addWebMessageListener(view, "boldlyHost", setOf(origin)) { _, message, from, isMainFrame, proxy ->
            if (!isMainFrame || from.toString().trimEnd('/') != origin) return@addWebMessageListener
            val m = runCatching { JSONObject(message.data ?: "") }.getOrNull() ?: return@addWebMessageListener
            if (m.optBoolean("ready")) { page.proxy = proxy; page.away = null; page.ready.countDown(); return@addWebMessageListener }
            waiting.remove(m.optInt("id"))?.invoke(m)
        }
        WebViewCompat.addDocumentStartJavaScript(view, BRIDGE + "\n;(function(){\n" + p.script + "\n})();", setOf(origin))
        pages[p.name] = page
        view.loadUrl(p.m.optString("open").takeIf { it.startsWith(origin) } ?: p.site)
        sweep()
        return page
    }

    private fun close(name: String) { pages.remove(name)?.view?.let { runCatching { it.stopLoading(); it.destroy() } } }

    // Pages unused for five minutes are closed.
    private fun sweep() {
        main.removeCallbacksAndMessages(SWEEP)
        main.postAtTime({
            val now = System.currentTimeMillis()
            pages.filterValues { now - it.used > KEEP }.keys.toList().forEach(::close)
            if (pages.isNotEmpty()) sweep()
        }, SWEEP, android.os.SystemClock.uptimeMillis() + KEEP)
    }

    companion object {
        private const val KEEP = 5 * 60_000L
        private val SWEEP = Any()

        fun allowed(host: String?, hosts: List<String>) = host != null && hosts.any { h -> host == h || host.endsWith(".$h") }

        // The same settings for the hidden page and the one the person signs in on, so the site sees one browser.
        @SuppressLint("SetJavaScriptEnabled")
        fun setUp(view: WebView, desktop: Boolean) {
            view.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                setSupportMultipleWindows(false)
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                // Desktop: the full site, not the mobile one that pushes its app.
                if (desktop) {
                    val chrome = Regex("Chrome/([0-9.]+)").find(WebSettings.getDefaultUserAgent(view.context))?.groupValues?.get(1) ?: "120.0.0.0"
                    userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
                    useWideViewPort = true
                    loadWithOverviewMode = true
                }
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
        }

        // Put in before the plugin's script: boldly.read(name, fn) and boldly.act(name, fn)
        // register what the plugin answers; fn gets the params and may return a promise.
        private val BRIDGE = """
            (function () {
              var host = window.boldlyHost;
              if (!host || window.boldly) return;
              var handlers = {};
              function on(name, fn) { handlers[name] = fn; }
              window.boldly = { read: on, act: on };
              function say(o) { host.postMessage(JSON.stringify(o)); }
              host.onmessage = function (e) {
                var m; try { m = JSON.parse(e.data); } catch (_) { return; }
                var fn = handlers[m.verb];
                Promise.resolve().then(function () {
                  if (!fn) throw new Error('this plugin has no ' + m.verb);
                  return fn(m.params || {});
                }).then(function (r) { say({ id: m.id, ok: true, result: r === undefined ? null : r }); },
                        function (err) { say({ id: m.id, ok: false, error: String((err && err.message) || err) }); });
              };
              function ready() { say({ ready: true }); }
              if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', ready); else ready();
            })();
        """.trimIndent()
    }
}
