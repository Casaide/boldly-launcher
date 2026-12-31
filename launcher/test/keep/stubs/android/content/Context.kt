package android.content

// Just enough of Android's Context for Keep to run on a computer.
open class Context(private val root: java.io.File) {
    open val applicationContext: Context get() = this
    open val cacheDir: java.io.File get() = root
    open fun getExternalCacheDir(): java.io.File? = root
    @Suppress("UNCHECKED_CAST") open fun <T> getSystemService(c: Class<T>): T? = android.net.ConnectivityManager() as T
}
