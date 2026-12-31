package casa.cassidy.boldly

// Measuring only (try-boot branch): milliseconds since the process started.
object BootLog {
    fun mark(what: String) = android.util.Log.i("BoldlyBoot", "$what +${android.os.SystemClock.uptimeMillis() - android.os.Process.getStartUptimeMillis()} ms [${Thread.currentThread().name}]")
}
