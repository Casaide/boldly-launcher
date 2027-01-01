package casa.cassidy.boldly

import android.app.Activity
import android.content.Context

// The build from GitHub has no Play library: Play never installs it, so
// there's never an update from Play to tell of (see the Play build's own).
object PlayUpdate {
    const val REQUEST = 7301
    fun check(c: Context, tell: (PlayState) -> Unit) {}
    fun start(a: Activity) {}
    fun finish(c: Context) {}
}
