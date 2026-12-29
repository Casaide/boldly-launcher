package casa.cassidy.boldly.kit

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import casa.cassidy.boldly.Problem
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

// What the phone verbs need from the screen: the activity in front (for
// NFC reader mode and the window's brightness), the main thread, and asking
// Android for a permission the first time a verb needs it. Boldly's verbs run from home, widgets, routines and
// Terminal, so the ask is a see-through activity of its own (AskActivity).
internal class Front(private val context: Context) {
    val main = Handler(Looper.getMainLooper())
    @Volatile var activity: Activity? = null
        private set

    init {
        (context.applicationContext as Application).registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { if (a !is AskActivity) activity = a }
            override fun onActivityPaused(a: Activity) { if (activity === a) activity = null }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) { if (activity === a) activity = null }
        })
    }

    fun shown(what: String): Activity = activity ?: throw Problem("Open Boldly first: $what needs it on screen")

    fun granted(perm: String) = context.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    private val askLock = Object()

    // Asks for the perms not granted yet and waits for the answer. A no to
    // all of them is a Problem that says where to allow it.
    fun need(what: String, vararg perms: String) = synchronized(askLock) {
        val missing = perms.filter { !granted(it) }
        if (missing.isEmpty()) return
        val latch = CountDownLatch(1)
        AskActivity.waiting = latch
        val started = runCatching {
            context.startActivity(Intent(context, AskActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra("perms", missing.toTypedArray()))
        }.isSuccess
        if (started) latch.await(60, TimeUnit.SECONDS)
        AskActivity.waiting = null
        if (perms.none(::granted)) throw Problem("Boldly may not use $what. Allow it in Android's settings for Boldly.")
    }

    fun <T> onMain(f: Callable<T>): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return f.call()
        val out = AtomicReference<T>()
        val failed = AtomicReference<Exception>()
        val done = CountDownLatch(1)
        main.post { try { out.set(f.call()) } catch (e: Exception) { failed.set(e) }; done.countDown() }
        if (!done.await(10, TimeUnit.SECONDS)) throw Problem("The screen didn't answer in time")
        failed.get()?.let { throw it }
        return out.get()
    }
}

// See-through: asks Android for permissions, then closes. Front.need waits on it.
class AskActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val perms = intent.getStringArrayExtra("perms")
        if (perms.isNullOrEmpty()) { done(); return }
        if (b == null) requestPermissions(perms, 1)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) = done()

    private fun done() {
        waiting?.countDown()
        finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        @Volatile var waiting: CountDownLatch? = null
    }
}
