package casa.cassidy.boldly.term

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.FileObserver
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.Process
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Terminal's scripts, offered to Boldly the way any app offers capabilities
 * (docs/android.md), with a list that changes: LIST asks for it, and NEWS
 * "plugins.changed" says it changed. CALL carries the plugin's name. Only an
 * app signed with Terminal's own key (Boldly) is answered. Binding starts
 * Terminal's process, so scripts run with Terminal closed.
 */
class CapsService : Service() {
    companion object {
        const val CALL = 1; const val RESULT = 2; const val ERROR = 3; const val WATCH = 4; const val UNWATCH = 5; const val NEWS = 6
        const val LIST = 7; const val LISTED = 8
        const val CHANGED = "plugins.changed"
    }

    private val pool = Executors.newFixedThreadPool(4)
    private val watchers = mutableSetOf<Messenger>()
    private lateinit var messenger: Messenger
    private var observer: FileObserver? = null

    override fun onCreate() {
        super.onCreate()
        val t = HandlerThread("caps").apply { start() }
        // Only an app signed with Terminal's key gets in; others are dropped unread.
        messenger = guarded(Messenger(object : Handler(t.looper) {
            override fun handleMessage(m: Message) { runCatching { take(m) } }
            fun take(m: Message) {
                if (packageManager.checkSignatures(Process.myUid(), m.sendingUid) != PackageManager.SIGNATURE_MATCH) return
                val d = m.data; val to = m.replyTo ?: return
                when (m.what) {
                    WATCH -> if (d.getString("event") == CHANGED) synchronized(watchers) { watchers.add(to) }
                    UNWATCH -> synchronized(watchers) { watchers.remove(to) }
                    LIST -> pool.execute { answer(to, LISTED, Bundle().apply { putInt("id", d.getInt("id")); putString("list", Scripts.listing().toString()) }) }
                    CALL -> pool.execute { runCatching { call(to, d) } }
                }
            }
        })) { uid -> packageManager.checkSignatures(Process.myUid(), uid) == PackageManager.SIGNATURE_MATCH }
        observer = object : FileObserver(Scripts.dir, CLOSE_WRITE or MOVED_TO or MOVED_FROM or DELETE or CREATE) {
            override fun onEvent(e: Int, path: String?) {
                val news = synchronized(watchers) { watchers.toList() }
                news.forEach { answer(it, NEWS, Bundle().apply { putString("event", CHANGED) }) }
            }
        }.also { it.startWatching() }
    }

    private fun call(to: Messenger, d: Bundle) {
        val id = d.getInt("id")
        val b = Bundle().apply { putInt("id", id) }
        try {
            val plugin = d.getString("plugin").orEmpty()
            if (Scripts.file(plugin)?.exists() != true) throw NoSuchElementException("no plugin called $plugin")
            b.putString("result", Scripts.call(plugin, d.getString("verb").orEmpty(), JSONObject(d.getString("params") ?: "{}")))
            answer(to, RESULT, b)
        } catch (e: Exception) {
            b.putString("code", when (e) { is Scripts.Away -> "away"; is NoSuchElementException -> "unknown"; else -> "failed" })
            b.putString("text", e.message ?: "it failed")
            answer(to, ERROR, b)
        }
    }

    private fun answer(to: Messenger, what: Int, b: Bundle) {
        runCatching { to.send(Message.obtain(null, what).apply { data = b }) }.onFailure { synchronized(watchers) { watchers.remove(to) } }
    }

    override fun onBind(i: Intent): IBinder = messenger.binder

    override fun onDestroy() { observer?.stopWatching(); pool.shutdown(); super.onDestroy() }
}
