package casa.cassidy.boldly

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

// Measuring only (try-boot branch): milliseconds since the process started,
// and the main thread's stack whenever it is stuck for 250 ms during the first 20 s.
object BootLog {
    fun mark(what: String) = Log.i("BoldlyBoot", "$what +${SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()} ms [${Thread.currentThread().name}]")

    @Volatile private var beat = 0L
    private var watching = false
    fun watch() {
        if (watching) return
        watching = true
        val main = Handler(Looper.getMainLooper())
        val t = Looper.getMainLooper().thread
        val end = SystemClock.uptimeMillis() + 20_000
        Thread({
            var told = 0L
            while (SystemClock.uptimeMillis() < end) {
                val asked = SystemClock.uptimeMillis()
                main.postAtFrontOfQueue { beat = SystemClock.uptimeMillis() }
                Thread.sleep(250)
                if (beat < asked && asked - told > 1000) {
                    told = asked
                    Log.i("BoldlyBoot", "main stuck since +${asked - android.os.Process.getStartUptimeMillis()} ms:\n" + t.stackTrace.take(18).joinToString("\n") { "    at $it" })
                }
            }
        }, "boot-watch").apply { isDaemon = true }.start()
    }
}
