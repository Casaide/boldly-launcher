package android.net

// A test sets metered to play at being on mobile data.
class ConnectivityManager { val isActiveNetworkMetered: Boolean get() = metered
    companion object { @JvmStatic var metered = false } }
