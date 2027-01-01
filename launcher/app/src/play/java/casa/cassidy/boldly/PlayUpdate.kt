package casa.cassidy.boldly

import android.app.Activity
import android.content.Context
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability

// Play's own update prompt, for a copy Play installed (the Play build only).
// It talks to the Play Store app on this phone; whatever goes wrong there is
// no update, never an error.
object PlayUpdate {
    const val REQUEST = 7301
    private var manager: AppUpdateManager? = null
    private var tell: (PlayState) -> Unit = {}
    // The new version's code, which news of its download doesn't carry.
    private var code = 0

    private fun manager(c: Context): AppUpdateManager = manager ?: AppUpdateManagerFactory.create(c.applicationContext).also { m ->
        manager = m
        val app = c.applicationContext
        m.registerListener { s ->
            val state = stateOf(s.installStatus())
            // Failed or cancelled: whether it can still be had is Play's to say.
            if (state == "none" || code == 0) check(app, tell)
            else tell(PlayState(state, code, percent(s.bytesDownloaded(), s.totalBytesToDownload())))
        }
    }

    fun check(c: Context, tell: (PlayState) -> Unit) {
        this.tell = tell
        runCatching { manager(c).appUpdateInfo.addOnSuccessListener { runCatching { say(it) } } }
    }

    // Play's prompt, with what Play says just now.
    fun start(a: Activity) {
        runCatching {
            manager(a).appUpdateInfo.addOnSuccessListener { info ->
                runCatching { if (takes(info)) manager(a).startUpdateFlowForResult(info, a, AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build(), REQUEST) else say(info) }
            }
        }
    }

    // Downloaded: Play closes Boldly and opens the new one.
    fun finish(c: Context) { runCatching { manager(c).completeUpdate() } }

    private fun takes(i: AppUpdateInfo) = i.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE && i.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)

    private fun say(i: AppUpdateInfo) {
        code = i.availableVersionCode()
        val state = stateOf(i.installStatus()).let { if (it == "none" && takes(i)) "available" else it }
        tell(PlayState(state, code, percent(i.bytesDownloaded(), i.totalBytesToDownload())))
    }

    private fun stateOf(status: Int) = when (status) {
        InstallStatus.DOWNLOADED -> "ready"
        InstallStatus.PENDING, InstallStatus.DOWNLOADING, InstallStatus.INSTALLING -> "downloading"
        else -> "none"
    }

    private fun percent(done: Long, all: Long) = if (all <= 0) 0 else (done * 100 / all).toInt()
}
